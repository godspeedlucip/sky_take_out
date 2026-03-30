import http from "k6/http";
import { check, sleep } from "k6";
import exec from "k6/execution";
import { Counter, Rate, Trend } from "k6/metrics";

const SCRIPT_TAG = `k6_backend_redis_${Date.now()}`;

const BASE_URL = __ENV.BASE_URL || "http://127.0.0.1:8081";
const USER_TOKEN = __ENV.USER_TOKEN || "eyJhbGciOiJIUzI1NiJ9.eyJleHAiOjE3NzU0MDg0MDgsInVzZXJJZCI6NH0.KkjV3E_5xe2kNuo3mlxWLdCsvarJHel4iMcpexZZTkU";;

const THINK_TIME_MS = Number(__ENV.THINK_TIME_MS || 5);
const LIKELY_MISS_LATENCY_MS = Number(__ENV.LIKELY_MISS_LATENCY_MS || 25);
const COLD_PHASE_SECONDS = Number(__ENV.COLD_PHASE_SECONDS || 15);

const DISH_LIST_PATH = __ENV.DISH_LIST_PATH || "/user/dish/list";
const SETMEAL_LIST_PATH = __ENV.SETMEAL_LIST_PATH || "/user/setmeal/list";

const EXISTING_CATEGORY_IDS = (__ENV.EXISTING_CATEGORY_IDS || "1,2,3")
  .split(",")
  .map((s) => Number(s.trim()))
  .filter((n) => Number.isFinite(n));

const PENETRATION_ID_START = Number(__ENV.PENETRATION_ID_START || 900000);
const PENETRATION_ID_SPAN = Number(__ENV.PENETRATION_ID_SPAN || 500000);
const HOT_CATEGORY_ID = Number(__ENV.HOT_CATEGORY_ID || (EXISTING_CATEGORY_IDS[0] || 1));

const WARMUP_EXISTING = __ENV.WARMUP_EXISTING === "1";
const WARMUP_SETMEAL = __ENV.WARMUP_SETMEAL === "1";

const DEBUG_SAMPLE_RATE = Number(__ENV.DEBUG_SAMPLE_RATE || 0.001);

const avalancheLatency = new Trend("redis_avalanche_latency_ms");
const penetrationLatency = new Trend("redis_penetration_latency_ms");
const breakdownLatency = new Trend("redis_breakdown_latency_ms");

const avalancheHttpFailRate = new Rate("redis_avalanche_http_fail_rate");
const penetrationHttpFailRate = new Rate("redis_penetration_http_fail_rate");
const breakdownHttpFailRate = new Rate("redis_breakdown_http_fail_rate");

const avalancheBizFailRate = new Rate("redis_avalanche_biz_fail_rate");
const penetrationBizFailRate = new Rate("redis_penetration_biz_fail_rate");
const breakdownBizFailRate = new Rate("redis_breakdown_biz_fail_rate");

const avalancheLikelyMissRate = new Rate("redis_avalanche_likely_miss_rate");
const penetrationLikelyMissRate = new Rate("redis_penetration_likely_miss_rate");
const breakdownLikelyMissRate = new Rate("redis_breakdown_likely_miss_rate");

const avalancheReqCount = new Counter("redis_avalanche_req_count");
const penetrationReqCount = new Counter("redis_penetration_req_count");
const breakdownReqCount = new Counter("redis_breakdown_req_count");
const breakdownHotspotReqCount = new Counter("redis_breakdown_hotspot_req_count");

export const options = {
  scenarios: {
    avalanche: {
      executor: "constant-arrival-rate",
      rate: Number(__ENV.AVALANCHE_RATE || 1200),
      timeUnit: "1s",
      duration: __ENV.AVALANCHE_DURATION || "45s",
      preAllocatedVUs: Number(__ENV.AVALANCHE_PRE_VUS || 300),
      maxVUs: Number(__ENV.AVALANCHE_MAX_VUS || 1200),
      exec: "cacheAvalanche",
      tags: { scene: "avalanche" },
    },
    penetration: {
      executor: "constant-arrival-rate",
      rate: Number(__ENV.PENETRATION_RATE || 1200),
      timeUnit: "1s",
      duration: __ENV.PENETRATION_DURATION || "45s",
      preAllocatedVUs: Number(__ENV.PENETRATION_PRE_VUS || 300),
      maxVUs: Number(__ENV.PENETRATION_MAX_VUS || 1200),
      exec: "cachePenetration",
      startTime: __ENV.PENETRATION_START || "5s",
      tags: { scene: "penetration" },
    },
    breakdown: {
      executor: "constant-arrival-rate",
      rate: Number(__ENV.BREAKDOWN_RATE || 1800),
      timeUnit: "1s",
      duration: __ENV.BREAKDOWN_DURATION || "45s",
      preAllocatedVUs: Number(__ENV.BREAKDOWN_PRE_VUS || 400),
      maxVUs: Number(__ENV.BREAKDOWN_MAX_VUS || 1500),
      exec: "cacheBreakdown",
      startTime: __ENV.BREAKDOWN_START || "10s",
      tags: { scene: "breakdown" },
    },
  },
  thresholds: {
    "redis_avalanche_latency_ms{scene:avalanche}": ["p(95)<1500"],
    "redis_penetration_latency_ms{scene:penetration}": ["p(95)<1500"],
    "redis_breakdown_latency_ms{scene:breakdown}": ["p(95)<1500"],
    "redis_breakdown_http_fail_rate{scene:breakdown}": ["rate<0.1"],
    "redis_avalanche_req_count{scene:avalanche}": ["count>1000"],
    "redis_penetration_req_count{scene:penetration}": ["count>1000"],
    "redis_breakdown_req_count{scene:breakdown}": ["count>1000"],
  },
};

function sleepMs(ms) {
  sleep(ms / 1000);
}

function authHeaders() {
  return {
    "Content-Type": "application/json",
    authentication: USER_TOKEN,
  };
}

function safeJson(res) {
  try {
    return JSON.parse(res.body || "{}");
  } catch (_e) {
    return null;
  }
}

function isBizOk(res, body) {
  return res.status === 200 && body && body.code === 1;
}

function pickExistingCategory() {
  return EXISTING_CATEGORY_IDS[Math.floor(Math.random() * EXISTING_CATEGORY_IDS.length)];
}

function randomInvalidCategory() {
  return PENETRATION_ID_START + Math.floor(Math.random() * PENETRATION_ID_SPAN);
}

function sampleLog(prefix, scene, phase, res, body) {
  if (Math.random() > DEBUG_SAMPLE_RATE) return;
  const shortBody = body ? JSON.stringify(body) : (res.body || "").slice(0, 200);
  console.log(`[${prefix}] scene=${scene} phase=${phase} status=${res.status} body=${shortBody}`);
}

function requestList(path, categoryId, tags) {
  return http.get(`${BASE_URL}${path}?categoryId=${categoryId}`, {
    headers: authHeaders(),
    timeout: "15s",
    tags,
  });
}

function phaseFromStart(setupData) {
  const startedAtEpochMs = setupData && setupData.startedAtEpochMs ? setupData.startedAtEpochMs : Date.now();
  const elapsed = (Date.now() - startedAtEpochMs) / 1000;
  return elapsed < COLD_PHASE_SECONDS ? "cold" : "hot";
}

function record(scene, phase, res, latencyMetric, httpFailRate, bizFailRate, likelyMissRate, reqCounter) {
  const tags = { scene, phase };
  const body = safeJson(res);
  const bizOk = isBizOk(res, body);
  const duration = res.timings.duration;

  latencyMetric.add(duration, tags);
  httpFailRate.add(res.status !== 200, tags);
  bizFailRate.add(!bizOk, tags);
  likelyMissRate.add(duration >= LIKELY_MISS_LATENCY_MS, tags);
  reqCounter.add(1, tags);

  check(res, {
    "http status is 200": (r) => r.status === 200,
    "biz code is 1": () => bizOk,
  });

  if (!bizOk) {
    sampleLog("backend-cache-scene", scene, phase, res, body);
  }
}

export function setup() {
  if (!USER_TOKEN) {
    throw new Error("USER_TOKEN is empty. /user/** endpoints require authentication header.");
  }
  if (EXISTING_CATEGORY_IDS.length === 0) {
    throw new Error("EXISTING_CATEGORY_IDS is empty.");
  }

  if (WARMUP_EXISTING) {
    for (const categoryId of EXISTING_CATEGORY_IDS) {
      requestList(DISH_LIST_PATH, categoryId, { scene: "warmup", endpoint: "dish" });
      if (WARMUP_SETMEAL) {
        requestList(SETMEAL_LIST_PATH, categoryId, { scene: "warmup", endpoint: "setmeal" });
      }
    }
  }

  return {
    startedAt: new Date().toISOString(),
    startedAtEpochMs: Date.now(),
    testRunTag: SCRIPT_TAG,
  };
}

export function cacheAvalanche(setupData) {
  const scene = exec.scenario.name;
  const phase = phaseFromStart(setupData);
  const categoryId = pickExistingCategory();
  const endpoint = Math.random() < 0.7 ? "dish" : "setmeal";
  const path = endpoint === "dish" ? DISH_LIST_PATH : SETMEAL_LIST_PATH;

  const res = requestList(path, categoryId, { scene, phase, endpoint });
  record(scene, phase, res, avalancheLatency, avalancheHttpFailRate, avalancheBizFailRate, avalancheLikelyMissRate, avalancheReqCount);

  sleepMs(THINK_TIME_MS);
}

export function cachePenetration(setupData) {
  const scene = exec.scenario.name;
  const phase = phaseFromStart(setupData);
  const categoryId = randomInvalidCategory();

  const res = requestList(DISH_LIST_PATH, categoryId, { scene, phase, endpoint: "dish" });
  record(scene, phase, res, penetrationLatency, penetrationHttpFailRate, penetrationBizFailRate, penetrationLikelyMissRate, penetrationReqCount);

  sleepMs(THINK_TIME_MS);
}

export function cacheBreakdown(setupData) {
  const scene = exec.scenario.name;
  const phase = phaseFromStart(setupData);

  const res = requestList(DISH_LIST_PATH, HOT_CATEGORY_ID, { scene, phase, endpoint: "dish", pattern: "hotspot" });
  record(scene, phase, res, breakdownLatency, breakdownHttpFailRate, breakdownBizFailRate, breakdownLikelyMissRate, breakdownReqCount);
  breakdownHotspotReqCount.add(1, { scene, phase });

  sleepMs(THINK_TIME_MS);
}

export function handleSummary(data) {
  const runTag = data && data.setup_data && data.setup_data.testRunTag ? data.setup_data.testRunTag : SCRIPT_TAG;

  const report = {
    testRunTag: runTag,
    generatedAt: new Date().toISOString(),
    testType: "backend-cache-protection-stress",
    script: "redis_cache_patterns.js",
    config: {
      baseUrl: BASE_URL,
      thinkTimeMs: THINK_TIME_MS,
      likelyMissLatencyMs: LIKELY_MISS_LATENCY_MS,
      coldPhaseSeconds: COLD_PHASE_SECONDS,
      dishListPath: DISH_LIST_PATH,
      setmealListPath: SETMEAL_LIST_PATH,
      existingCategoryIds: EXISTING_CATEGORY_IDS,
      penetrationIdStart: PENETRATION_ID_START,
      penetrationIdSpan: PENETRATION_ID_SPAN,
      hotCategoryId: HOT_CATEGORY_ID,
      warmupExisting: WARMUP_EXISTING,
      warmupSetmeal: WARMUP_SETMEAL,
      avalanche: {
        rate: Number(__ENV.AVALANCHE_RATE || 1200),
        duration: __ENV.AVALANCHE_DURATION || "45s",
      },
      penetration: {
        rate: Number(__ENV.PENETRATION_RATE || 1200),
        duration: __ENV.PENETRATION_DURATION || "45s",
      },
      breakdown: {
        rate: Number(__ENV.BREAKDOWN_RATE || 1800),
        duration: __ENV.BREAKDOWN_DURATION || "45s",
      },
    },
    k6Summary: data,
    notes: [
      "This script only calls backend HTTP endpoints (simulated user access).",
      "Likely miss rate is heuristic based on latency threshold, not direct Redis GET miss.",
      "Compare metrics by phase tag (cold/hot) to validate whether cache warming/protection is visible.",
      "Current project DishController active path has no TTL/lock; observed protection depends on backend implementation.",
    ],
  };

  return {
    stdout: `\nTEST_RUN_TAG=${runTag}\n`,
    [`summary_${runTag}.json`]: JSON.stringify(report, null, 2),
  };
}
