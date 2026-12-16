import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate, Counter } from 'k6/metrics';
import { SharedArray } from 'k6/data';

const loginDuration = new Trend('login_duration_ms');
const errorRate = new Rate('error_rate');
// 503 LOGIN_BUSY là từ chối chủ động khi quá tải (ADR-08): đếm riêng, không tính vào error_rate.
const loginBusy = new Counter('login_busy');
const loginSuccess = new Counter('login_success');
const loginOkDuration = new Trend('login_ok_duration_ms');

const accounts = new SharedArray('accounts', function () {
  return JSON.parse(open('./accounts.json'));
});

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080/api/v1';
const PASSWORD = __ENV.STUDENT_PASSWORD || 'password123';
const TARGET_VUS = parseInt(__ENV.VUS || '100', 10);
const OFFSET = parseInt(__ENV.ACCOUNT_OFFSET || '0', 10);

// Kiểm tra cấu hình tài khoản trước khi chạy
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
    login_ramp: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '15s', target: TARGET_VUS },
        { duration: '30s', target: TARGET_VUS },
        { duration: '15s', target: 0 },
      ],
      gracefulRampDown: '5s',
    },
  },
  thresholds: {
    login_duration_ms: ['p(95)<2000'],
    error_rate: ['rate<0.01'],
  },
};

export default function () {
  // Mỗi VU sử dụng một tài khoản riêng
  const accountIndex = OFFSET + __VU - 1;
  const account = accounts[accountIndex];

  const payload = JSON.stringify({
    code: account.code,
    password: PASSWORD,
  });

  const params = {
    headers: {
      'Content-Type': 'application/json',
    },
  };

  const start = Date.now();
  const res = http.post(
    `${BASE_URL}/auth/login`,
    payload,
    params
  );
  loginDuration.add(Date.now() - start);

  if (res.status === 503 && isLoginBusy(res)) {
    loginBusy.add(1);
    check(res, { 'login busy has Retry-After': (r) => !!r.headers['Retry-After'] });
    sleep(retryAfterSeconds(res));
    return;
  }

  let hasAccessToken = false;

  if (res.status === 200) {
    try {
      const body = JSON.parse(res.body);
      hasAccessToken =
        typeof body.accessToken === 'string' &&
        body.accessToken.length > 0;
    } catch (e) {
      // Phản hồi không đúng định dạng JSON
    }
  }

  const success = check(res, {
    'login status is 200': (r) => r.status === 200,
    'login returns accessToken': () => hasAccessToken,
  });

  errorRate.add(!success);
  if (success) {
    loginSuccess.add(1);
    loginOkDuration.add(res.timings.duration);
  }
  sleep(1);
}

function isLoginBusy(res) {
  try {
    return JSON.parse(res.body).code === 'LOGIN_BUSY';
  } catch (e) {
    return false;
  }
}

// Chờ đúng số giây server yêu cầu trong Retry-After (mặc định 1 s).
function retryAfterSeconds(res) {
  const v = parseInt(res.headers['Retry-After'] || '1', 10);
  return Number.isFinite(v) && v > 0 ? v : 1;
}
