import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate, Counter } from 'k6/metrics';
import { SharedArray } from 'k6/data';

const loginDuration = new Trend('login_duration_ms');
const enrollDuration = new Trend('enroll_duration_ms');
const cancelDuration = new Trend('cancel_duration_ms');
const errorRate = new Rate('error_rate');
const idempotentReplays = new Counter('idempotent_replays');

const accounts = new SharedArray('accounts', function () {
  return JSON.parse(open('./accounts.json'));
});

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080/api/v1';
const PASSWORD = __ENV.STUDENT_PASSWORD || 'password123';
const TARGET_VUS = parseInt(__ENV.VUS || '10000', 10);
const OFFSET = parseInt(__ENV.ACCOUNT_OFFSET || '0', 10);

let account = null;
let token = null;

// Đảm bảo đủ tài khoản riêng cho toàn bộ VU
if (
  !Number.isInteger(TARGET_VUS) ||
  TARGET_VUS <= 0 ||
  !Number.isInteger(OFFSET) ||
  OFFSET < 0 ||
  OFFSET + TARGET_VUS > accounts.length
) {
  throw new Error(
    `Invalid account configuration: VUS=${TARGET_VUS}, OFFSET=${OFFSET}, accounts=${accounts.length}`
  );
}

export const options = {
  scenarios: {
    dkhp_full: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '30s', target: TARGET_VUS },
        { duration: '60s', target: TARGET_VUS },
        { duration: '30s', target: 0 },
      ],
      gracefulRampDown: '10s',
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<3000', 'p(99)<5000'],
    error_rate: ['rate<0.01'],
  },
};

export default function () {
  // Mỗi VU được gán một tài khoản riêng
  if (account === null) {
    const accountIndex = OFFSET + __VU - 1;
    account = accounts[accountIndex];
  }

  // 1. Đăng nhập một lần cho mỗi VU, sau đó tái sử dụng JWT
  if (token === null) {
    const loginPayload = JSON.stringify({
      code: account.code,
      password: PASSWORD,
    });

    const loginStart = Date.now();
    const loginRes = http.post(
      `${BASE_URL}/auth/login`,
      loginPayload,
      {
        headers: { 'Content-Type': 'application/json' },
      }
    );
    loginDuration.add(Date.now() - loginStart);

    let accessToken = null;

    if (loginRes.status === 200) {
      try {
        accessToken = JSON.parse(loginRes.body).accessToken;
      } catch (e) {
        // Phản hồi không đúng định dạng
      }
    }

    const loginSuccess =
      loginRes.status === 200 &&
      typeof accessToken === 'string' &&
      accessToken.length > 0;

    errorRate.add(!loginSuccess);

    check(loginRes, {
      'login status is 200': (r) => r.status === 200,
      'login returns access token': () => loginSuccess,
    });

    if (!loginSuccess) {
      sleep(1);
      return;
    }

    token = accessToken;
  }

  const authHeaders = {
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
    },
  };

  // 2. Tra cứu đợt mở đăng ký
  const registrationRes = http.get(
    `${BASE_URL}/registration`,
    authHeaders
  );

  errorRate.add(registrationRes.status !== 200);

  check(registrationRes, {
    'registration status is 200': (r) => r.status === 200,
  });

  // 3. Tra cứu danh sách lớp còn chỗ
  const sectionsRes = http.get(
    `${BASE_URL}/sections?hasSeats=true&limit=10`,
    authHeaders
  );

  check(sectionsRes, {
    'sections status is 200': (r) => r.status === 200,
  });

  let sectionId = null;
  let sectionsData = null;

  try {
    sectionsData = JSON.parse(sectionsRes.body);
  } catch (e) {
    // Invalid JSON response
  }

  const sectionsOk =
    sectionsRes.status === 200 &&
    sectionsData !== null &&
    Array.isArray(sectionsData.items) &&
    sectionsData.items.length > 0 &&
    sectionsData.items.some(
      (item) => Number.isInteger(item.id) && item.id > 0
    );

  check(sectionsRes, {
    'sections status is 200': (r) => r.status === 200,
    'sections response has valid items': () => sectionsOk,
  });

  errorRate.add(!sectionsOk);

  if (!sectionsOk) {
    return;
  }

  const validSections = sectionsData.items.filter(
    (item) => Number.isInteger(item.id) && item.id > 0
  );

  const idx = Math.floor(Math.random() * validSections.length);
  sectionId = validSections[idx].id;


  // 4. Đăng ký học phần với Idempotency-Key
  const ikey = `k6-${account.code}-${Date.now()}-${Math.floor(Math.random() * 100000)}`;

  const enrollPayload = JSON.stringify({
    sectionIds: [sectionId],
  });

  const enrollParams = {
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
      'Idempotency-Key': ikey,
    },
  };

  const enrollStart = Date.now();

  const enrollRes = http.post(
    `${BASE_URL}/enrollments`,
    enrollPayload,
    enrollParams
  );

  enrollDuration.add(Date.now() - enrollStart);

  if (enrollRes.headers['X-Idempotent-Replay'] === 'true') {
    idempotentReplays.add(1);
  }

  // 201: đăng ký thành công
  // 409/422: xung đột nghiệp vụ được chấp nhận
  const enrollSuccess =
    enrollRes.status === 201 ||
    enrollRes.status === 409 ||
    enrollRes.status === 422;

  errorRate.add(!enrollSuccess);

  check(enrollRes, {
    'enroll result is expected': () => enrollSuccess,
  });

  let enrollmentId = null;
  if (enrollRes.status === 201) {
    try {
      const enrollData = JSON.parse(enrollRes.body);
      if (enrollData.items && enrollData.items.length > 0) {
        enrollmentId = enrollData.items[0].enrollmentId;
      }
    } catch (e) {
      // Không lấy được enrollmentId từ phản hồi
    }
  }

  // 5. Hủy đăng ký nếu đăng ký thành công
  if (enrollmentId) {
    sleep(1);
    const cancelStart = Date.now();

    const cancelRes = http.del(
      `${BASE_URL}/enrollments/${enrollmentId}`,
      null,
      authHeaders
    );

    cancelDuration.add(Date.now() - cancelStart);

    errorRate.add(cancelRes.status !== 204);

    check(cancelRes, {
      'cancel status is 204': (r) => r.status === 204,
    });
  }

  sleep(1);
}
