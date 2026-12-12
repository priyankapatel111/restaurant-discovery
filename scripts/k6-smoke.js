import http from "k6/http";
import { check, sleep } from "k6";

export const options = {
  vus: 10,
  duration: "30s",
  thresholds: {
    http_req_failed: ["rate<0.01"],
    http_req_duration: ["p(95)<250"],
  },
};

const BASE_URL = __ENV.BASE_URL || "http://localhost:8080";

export default function () {
  const listRes = http.get(
    `${BASE_URL}/v1/restaurants?city=Gurgaon&cuisine=South%20Indian&minRating=4&sort=rating&order=desc&limit=20`
  );
  check(listRes, { "list 200": (r) => r.status === 200 });

  const geoRes = http.get(
    `${BASE_URL}/v1/restaurants/search?q=Nearest%20place%20that%20serves%20Vada%20Pav&latitude=28.4595&longitude=77.0266`
  );
  check(geoRes, { "geo nl 200": (r) => r.status === 200 });

  sleep(0.2);
}
