import http from "k6/http";
import { check } from "k6";
import exec from "k6/execution";
import { Counter, Rate, Trend } from "k6/metrics";

const BASE_URL = "http://127.0.0.1:8081";
const USER_TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJleHAiOjE3NzU0MDg0MDgsInVzZXJJZCI6NH0.KkjV3E_5xe2kNuo3mlxWLdCsvarJHel4iMcpexZZTkU";
const ADDRESS_BOOK_ID = 2;
const ORDER_AMOUNT = 12.5;
const PAY_ORDER_NUMBER = "428870786158170112";
const TEST_RUN_TAG = `k6_${Date.now()}`;

const STAGE_DURATION_SECONDS = 120;
const DEBUG_SAMPLE_RATE = 0.001;

// Non-idempotent pressure: fixed at 100 users.
const UNIQUE_STAGE = { name: "submit_unique_100", rate: 100, vus: 100 };

// Idempotent pressure: 1000 -> 5000 users.
const IDEM_STAGES = [
  { name: "submit_same_idem_key_1k", rate: 1000, vus: 1000 },
  { name: "submit_same_idem_key_5k", rate: 5000, vus: 5000 },
];

const RUN_PAY_SCENARIO = true;
const PAY_RATE = 10;
const PAY_DURATION = "30s";
const PAY_PRE_VUS = 10;
const PAY_MAX_VUS = 100;

const submitLatency = new Trend("submit_latency_ms");
const submitHttpFailRate = new Rate("submit_http_fail_rate");
const submitBizFailRate = new Rate("submit_biz_fail_rate");
const submitStatus200 = new Counter("submit_status_200");
const submitStatus401 = new Counter("submit_status_401");
const submitStatus500 = new Counter("submit_status_500");
const submitStatusOther = new Counter("submit_status_other");

const submitBizOk = new Counter("submit_biz_ok_count");
const submitBizFail = new Counter("submit_biz_fail_count");
const dupReqHttp200 = new Counter("duplicate_request_http200_count");
const dupReqNon200 = new Counter("duplicate_request_non200_count");
const dupBizOk = new Counter("duplicate_request_biz_ok_count");
const dupBizFail = new Counter("duplicate_request_biz_fail_count");
const payReqHttp200 = new Counter("payment_repeat_http200_count");
const payReqNon200 = new Counter("payment_repeat_non200_count");
const payBizOk = new Counter("payment_repeat_biz_ok_count");
const payBizFail = new Counter("payment_repeat_biz_fail_count");

function createScenarios() {
  const scenarios = {};

  scenarios[UNIQUE_STAGE.name] = {
    executor: "constant-arrival-rate",
    rate: UNIQUE_STAGE.rate,
    timeUnit: "1s",
    duration: `${STAGE_DURATION_SECONDS}s`,
    preAllocatedVUs: UNIQUE_STAGE.vus,
    maxVUs: UNIQUE_STAGE.vus,
    startTime: "0s",
    exec: "submitUniqueKeys",
    tags: { stage: UNIQUE_STAGE.name },
  };

  for (let i = 0; i < IDEM_STAGES.length; i++) {
    const s = IDEM_STAGES[i];
    scenarios[s.name] = {
      executor: "constant-arrival-rate",
      rate: s.rate,
      timeUnit: "1s",
      duration: `${STAGE_DURATION_SECONDS}s`,
      preAllocatedVUs: s.vus,
      maxVUs: s.vus,
      startTime: `${(i + 1) * STAGE_DURATION_SECONDS}s`,
      exec: "submitSameKey",
      tags: { stage: s.name },
    };
  }

  const payStart = (1 + IDEM_STAGES.length) * STAGE_DURATION_SECONDS + 10;
  if (RUN_PAY_SCENARIO) {
    scenarios.repeat_payment_callback = {
      executor: "constant-arrival-rate",
      rate: PAY_RATE,
      timeUnit: "1s",
      duration: PAY_DURATION,
      preAllocatedVUs: PAY_PRE_VUS,
      maxVUs: PAY_MAX_VUS,
      startTime: `${payStart}s`,
      exec: "repeatPayment",
      tags: { stage: "repeat_payment_callback" },
    };
  }

  return scenarios;
}

function createThresholds() {
  const thresholds = {
    submit_http_fail_rate: ["rate<0.05"],
    submit_biz_fail_rate: ["rate<0.20"],
  };

  const stageNames = [UNIQUE_STAGE.name, ...IDEM_STAGES.map((s) => s.name)];
  for (const stageName of stageNames) {
    thresholds[`submit_latency_ms{stage:${stageName}}`] = ["p(95)<1200", "p(99)<2500"];
    thresholds[`submit_http_fail_rate{stage:${stageName}}`] = ["rate<0.05"];
    thresholds[`submit_biz_fail_rate{stage:${stageName}}`] = ["rate<0.20"];
  }

  return thresholds;
}

export const options = {
  scenarios: createScenarios(),
  thresholds: createThresholds(),
  summaryTrendStats: ["avg", "min", "med", "max", "p(90)", "p(95)", "p(99)", "count"],
};

function authHeaders(idempotencyKey = "") {
  const h = {
    "Content-Type": "application/json",
    authentication: USER_TOKEN,
  };
  if (idempotencyKey) h["Idempotency-Key"] = idempotencyKey;
  return h;
}

function submitPayload() {
  return JSON.stringify({
    addressBookId: ADDRESS_BOOK_ID,
    amount: ORDER_AMOUNT,
    remark: TEST_RUN_TAG,
    packAmount: 1,
    tablewareNumber: 1,
    tablewareStatus: 1,
    payMethod: 1,
  });
}

function tryJson(res) {
  try {
    return JSON.parse(res.body || "{}");
  } catch (_e) {
    return null;
  }
}

function bucketSubmitStatus(status, tags) {
  if (status === 200) submitStatus200.add(1, tags);
  else if (status === 401) submitStatus401.add(1, tags);
  else if (status === 500) submitStatus500.add(1, tags);
  else submitStatusOther.add(1, tags);
}

function sampleErrorLog(tag, stage, res, json) {
  if (Math.random() > DEBUG_SAMPLE_RATE) return;
  const body = json ? JSON.stringify(json) : (res.body || "").slice(0, 300);
  console.log(`[${tag}] stage=${stage} status=${res.status} body=${body}`);
}

export function setup() {
  if (!USER_TOKEN) {
    throw new Error("USER_TOKEN is empty.");
  }
  return { testRunTag: TEST_RUN_TAG };
}

export function submitUniqueKeys() {
  const stage = exec.scenario.name;
  const tags = { stage };
  const key = `${TEST_RUN_TAG}-uniq-${__VU}-${__ITER}-${Date.now()}`;

  const res = http.post(`${BASE_URL}/user/order/submit`, submitPayload(), {
    headers: authHeaders(key),
    timeout: "15s",
    tags,
  });

  submitLatency.add(res.timings.duration, tags);
  bucketSubmitStatus(res.status, tags);

  const json = tryJson(res);
  const httpOk = res.status === 200;
  const bizOk = httpOk && json && json.code === 1;

  submitHttpFailRate.add(!httpOk, tags);
  submitBizFailRate.add(!bizOk, tags);

  if (bizOk) submitBizOk.add(1, tags);
  else {
    submitBizFail.add(1, tags);
    sampleErrorLog("submit_unique", stage, res, json);
  }

  check(res, {
    "submit http status == 200": (r) => r.status === 200,
    "submit biz code == 1": () => bizOk,
  });
}

export function submitSameKey() {
  const stage = exec.scenario.name;
  const tags = { stage };
  const sameKey = `${TEST_RUN_TAG}-fixed-idem-key-001`;

  const res = http.post(`${BASE_URL}/user/order/submit`, submitPayload(), {
    headers: authHeaders(sameKey),
    timeout: "15s",
    tags,
  });

  const json = tryJson(res);
  const httpOk = res.status === 200;
  const bizOk = httpOk && json && json.code === 1;

  if (httpOk) dupReqHttp200.add(1, tags);
  else dupReqNon200.add(1, tags);

  if (bizOk) dupBizOk.add(1, tags);
  else {
    dupBizFail.add(1, tags);
    sampleErrorLog("submit_same_key", stage, res, json);
  }

  submitLatency.add(res.timings.duration, tags);
  bucketSubmitStatus(res.status, tags);
  submitHttpFailRate.add(!httpOk, tags);
  submitBizFailRate.add(!bizOk, tags);
}

export function repeatPayment() {
  if (!PAY_ORDER_NUMBER) return;

  const stage = exec.scenario.name;
  const tags = { stage };
  const body = JSON.stringify({
    orderNumber: PAY_ORDER_NUMBER,
    payMethod: 1,
  });

  const res = http.put(`${BASE_URL}/user/order/payment`, body, {
    headers: authHeaders(""),
    timeout: "15s",
    tags,
  });

  const json = tryJson(res);
  const httpOk = res.status === 200;
  const bizOk = httpOk && json && json.code === 1;

  if (httpOk) payReqHttp200.add(1, tags);
  else payReqNon200.add(1, tags);

  if (bizOk) payBizOk.add(1, tags);
  else {
    payBizFail.add(1, tags);
    sampleErrorLog("repeat_payment", stage, res, json);
  }
}

export function handleSummary(data) {
  const sql = `-- Auto-generated post-check SQL for run tag: ${TEST_RUN_TAG}\n\n` +
`-- 1) Duplicate order numbers in this run\n` +
`select number, count(*) as c\nfrom orders\nwhere remark = '${TEST_RUN_TAG}'\ngroup by number\nhaving c > 1;\n\n` +
`-- 2) Payment state consistency check in this run\n` +
`select id, number, status, pay_status, checkout_time\nfrom orders\nwhere remark = '${TEST_RUN_TAG}'\n  and ((pay_status = 1 and status < 2) or (pay_status = 0 and status >= 2));\n\n` +
`-- 3) Potential oversell check (requires stock baseline table prepared before test)\n` +
`select b.sku_key, b.baseline_stock, ifnull(s.sold_qty,0) sold_qty, (b.baseline_stock - ifnull(s.sold_qty,0)) as remain\n` +
`from k6_stock_baseline b\nleft join (\n  select\n    case when od.dish_id is not null then concat('dish:', od.dish_id)\n         when od.setmeal_id is not null then concat('setmeal:', od.setmeal_id)\n         else 'unknown' end as sku_key,\n    sum(od.number) as sold_qty\n  from order_detail od\n  join orders o on o.id = od.order_id\n  where o.remark = '${TEST_RUN_TAG}'\n  group by sku_key\n) s on s.sku_key = b.sku_key\nwhere b.run_tag = '${TEST_RUN_TAG}'\n  and (b.baseline_stock - ifnull(s.sold_qty,0)) < 0;\n`;

  return {
    stdout: `\nTEST_RUN_TAG=${TEST_RUN_TAG}\n`,
    [`postcheck_${TEST_RUN_TAG}.sql`]: sql,
    [`summary_${TEST_RUN_TAG}.json`]: JSON.stringify(data),
  };
}
