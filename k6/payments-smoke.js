import http from "k6/http";
import { check, sleep } from "k6";

export const options = {
  stages: [
    { duration: "15s", target: 10 },
    { duration: "30s", target: 25 },
    { duration: "15s", target: 0 },
  ],
};

const BASE = __ENV.BASE_URL || "http://localhost:8080/api/v1";
const API_KEY = __ENV.API_KEY || "";

export default function () {
  const headers = {
    "Content-Type": "application/json",
    Authorization: `Bearer ${API_KEY}`,
  };
  const res = http.get(`${BASE}/payments?size=20`, { headers });
  check(res, { "status is 200": (r) => r.status === 200 });
  sleep(0.2);
}
