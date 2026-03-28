// file: order_architecture_verify.js
import http from "k6/http";
import { check, sleep } from "k6";
import { Counter, Rate, Trend } from "k6/metrics";

const submitFailRate = new Rate("submit_fail_rate");
const submitLatency = new Trend("submit_latency_ms");
const duplicateAccepted = new Counter("duplicate_accepted_count");
const duplicateRejected = new Counter("duplicate_rejected_count");
const paymentRepeatAccepted = new Counter("payment_repeat_accepted_count");


// 下面的这些参数我都手动指定。就不需要命令行再去输入了
// const BASE_URL = __ENV.BASE_URL || "http://127.0.0.1:8081";
const BASE_URL = "http://127.0.0.1:8081";

// const USER_TOKEN = __ENV.USER_TOKEN || ""; // 你先从前端/接口拿一个有效用户token
const USER_TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJleHAiOjE3NzU0MDg0MDgsInVzZXJJZCI6NH0.KkjV3E_5xe2kNuo3mlxWLdCsvarJHel4iMcpexZZTkU"

// const ADDRESS_BOOK_ID = Number(__ENV.ADDRESS_BOOK_ID || 1);
const ADDRESS_BOOK_ID = Number(2);

// const ORDER_AMOUNT = Number(__ENV.ORDER_AMOUNT || 12.5);
const ORDER_AMOUNT = Number(12.5);

// 可选：如果你想验证支付回调幂等，先手工准备一个订单号
// const PAY_ORDER_NUMBER = __ENV.PAY_ORDER_NUMBER || "";
const PAY_ORDER_NUMBER = "428590427143147520";

export const options = {
  scenarios: {
    // 场景A：高并发下单（每次不同幂等键） -> 看吞吐、失败率、库存是否超卖
    burst_submit_unique_keys: {
      executor: "constant-vus",
      vus: 80,
      duration: "2m",
      exec: "submitUniqueKeys",
    },
    // 场景B：重复提交同一个幂等键 -> 应该最多只成功一次
    repeat_same_key: {
      executor: "constant-arrival-rate",
      rate: 20,
      timeUnit: "1s",
      duration: "1m",
      preAllocatedVUs: 20,
      exec: "submitSameKey",
      startTime: "5s",
    },
    // 场景C：重复支付回调 -> 状态只能推进一次（如果配置了订单号）
    repeat_payment_callback: {
      executor: "constant-arrival-rate",
      rate: 10,
      timeUnit: "1s",
      duration: "30s",
      preAllocatedVUs: 10,
      exec: "repeatPayment",
      startTime: "10s",
    },
  },
  thresholds: {
    submit_fail_rate: ["rate<0.15"],
    submit_latency_ms: ["p(95)<1200"],
  },
};

function authHeaders(idempotencyKey = "") {
  const h = {
    "Content-Type": "application/json",
    authentication: USER_TOKEN, // 你项目 user token header 名
  };
  if (idempotencyKey) h["Idempotency-Key"] = idempotencyKey;
  return h;
}

function submitPayload() {
  return JSON.stringify({
    addressBookId: ADDRESS_BOOK_ID,
    amount: ORDER_AMOUNT,
    remark: "k6 verify",
    packAmount: 1,
    tablewareNumber: 1,
    tablewareStatus: 1,
    payMethod: 1,
  });
}

export function submitUniqueKeys() {
  const key = `k6-uniq-${__VU}-${__ITER}-${Date.now()}`;
  const res = http.post(
    `${BASE_URL}/user/order/submit`,
    submitPayload(),
    { headers: authHeaders(key), timeout: "10s" }
  );

  submitLatency.add(res.timings.duration);
  const ok = check(res, {
    "submit status 200": (r) => r.status === 200,
  });

  submitFailRate.add(!ok);
  sleep(0.1);
}

export function submitSameKey() {
  const sameKey = "k6-fixed-idem-key-001";
  const res = http.post(
    `${BASE_URL}/user/order/submit`,
    submitPayload(),
    { headers: authHeaders(sameKey), timeout: "10s" }
  );

  const ok = res.status === 200;
  if (ok) {
    // 按你后端当前实现，重复可能返回处理中错误或直接复用结果
    // 这里只统计行为，不强假设文案
    if (res.body && res.body.includes("duplicate")) {
      duplicateRejected.add(1);
    } else {
      duplicateAccepted.add(1);
    }
  } else {
    duplicateRejected.add(1);
  }

  sleep(0.05);
}

export function repeatPayment() {
  if (!PAY_ORDER_NUMBER) return;

  const body = JSON.stringify({
    orderNumber: PAY_ORDER_NUMBER,
    payMethod: 1,
  });

  const res = http.put(
    `${BASE_URL}/user/order/payment`,
    body,
    { headers: authHeaders(""), timeout: "10s" }
  );

  if (res.status === 200) {
    paymentRepeatAccepted.add(1);
  }
  sleep(0.1);
}
