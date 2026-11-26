// 창의경영고 분실물 센터 — 카카오 로그인 서버
// 카카오 토큰(또는 웹의 인가 코드)을 확인하고 Firebase 로그인용 커스텀 토큰을 만들어 줍니다.
//
// 환경 변수
//   FIREBASE_SERVICE_ACCOUNT  Firebase 콘솔 › 프로젝트 설정 › 서비스 계정 › 새 비공개 키 (JSON 전체)
//   KAKAO_APP_ID              카카오 디벨로퍼스 › 앱 › 앱 키 위의 앱 ID (숫자)
//   KAKAO_REST_API_KEY        웹 로그인 인가 코드를 토큰으로 바꿀 때 사용
//   KAKAO_CLIENT_SECRET       (선택) 카카오 로그인 › 보안 › Client Secret을 켰다면
//   ALLOWED_ORIGINS           쉼표로 구분한 웹 주소 (기본: https://eunyool10.github.io)
//   PORT                      Render가 정해 줍니다.
import http from 'node:http';
import { initializeApp, cert } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore, FieldValue } from 'firebase-admin/firestore';

const env = process.env;
const ALLOWED = (env.ALLOWED_ORIGINS || 'https://eunyool10.github.io').split(',').map((s) => s.trim()).filter(Boolean);
const REDIRECT_PREFIX = 'https://eunyool10.github.io/changui-lost-found/';

let auth = null;
let db = null;
try {
  initializeApp({ credential: cert(JSON.parse(env.FIREBASE_SERVICE_ACCOUNT || '{}')) });
  auth = getAuth();
  db = getFirestore();
} catch (e) {
  console.error('Firebase 서비스 계정을 읽지 못했어요:', e.message);
}

// 아주 단순한 요청 제한: IP마다 1분에 20번
const hits = new Map();
function limited(ip) {
  const now = Date.now();
  const list = (hits.get(ip) || []).filter((t) => now - t < 60_000);
  list.push(now);
  hits.set(ip, list);
  if (hits.size > 5000) hits.clear();
  return list.length > 20;
}

function send(res, status, body, origin) {
  const headers = { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' };
  if (origin && ALLOWED.includes(origin)) {
    headers['access-control-allow-origin'] = origin;
    headers.vary = 'Origin';
  }
  res.writeHead(status, headers);
  res.end(JSON.stringify(body));
}

async function readJson(req) {
  let size = 0;
  const chunks = [];
  for await (const c of req) {
    size += c.length;
    if (size > 16_384) throw Object.assign(new Error('too large'), { status: 413 });
    chunks.push(c);
  }
  try { return JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}'); } catch { throw Object.assign(new Error('bad json'), { status: 400 }); }
}

async function kakaoTokenFromCode(code, redirectUri) {
  if (typeof redirectUri !== 'string' || !redirectUri.startsWith(REDIRECT_PREFIX)) {
    throw Object.assign(new Error('redirect'), { status: 400 });
  }
  const form = new URLSearchParams({ grant_type: 'authorization_code', client_id: env.KAKAO_REST_API_KEY || '', redirect_uri: redirectUri, code });
  if (env.KAKAO_CLIENT_SECRET) form.set('client_secret', env.KAKAO_CLIENT_SECRET);
  const r = await fetch('https://kauth.kakao.com/oauth/token', { method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded;charset=utf-8' }, body: form });
  const j = await r.json().catch(() => ({}));
  if (!r.ok || !j.access_token) throw Object.assign(new Error('kakao code'), { status: 401 });
  return j.access_token;
}

/** 이 토큰이 우리 카카오 앱에서 발급됐는지 확인하고 카카오 회원번호를 돌려줍니다. */
async function kakaoUserId(accessToken) {
  const info = await fetch('https://kapi.kakao.com/v1/user/access_token_info', { headers: { authorization: 'Bearer ' + accessToken } });
  const j = await info.json().catch(() => ({}));
  if (!info.ok || !j.id) throw Object.assign(new Error('kakao token'), { status: 401 });
  if (String(j.app_id) !== String(env.KAKAO_APP_ID)) throw Object.assign(new Error('other app'), { status: 401 });
  return String(j.id);
}

async function handleKakao(body) {
  if (!auth) throw Object.assign(new Error('server not configured'), { status: 503 });
  let token = typeof body.accessToken === 'string' ? body.accessToken : '';
  if (!token && typeof body.code === 'string') token = await kakaoTokenFromCode(body.code, body.redirectUri);
  if (!token || token.length > 2000) throw Object.assign(new Error('no token'), { status: 400 });
  const kakaoId = await kakaoUserId(token);

  // 지금 쓰던 계정(익명 포함)이 있으면 처음 카카오 로그인 때 그 계정에 연결해 글과 대화를 유지합니다.
  let currentUid = null;
  if (typeof body.idToken === 'string' && body.idToken) {
    try { currentUid = (await auth.verifyIdToken(body.idToken)).uid; } catch { currentUid = null; }
  }
  const ref = db.collection('kakaoLinks').doc(kakaoId);
  const uid = await db.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    if (snap.exists) return snap.get('uid');
    const target = currentUid || 'kakao_' + kakaoId;
    tx.set(ref, { uid: target, createdAt: FieldValue.serverTimestamp() });
    return target;
  });
  const customToken = await auth.createCustomToken(uid, { kakao: true });
  return { customToken, linked: uid === currentUid, switched: !!currentUid && uid !== currentUid };
}

http.createServer(async (req, res) => {
  const origin = req.headers.origin || '';
  const url = new URL(req.url, 'http://x');
  if (req.method === 'OPTIONS') {
    res.writeHead(204, ALLOWED.includes(origin) ? {
      'access-control-allow-origin': origin, 'access-control-allow-methods': 'POST, OPTIONS',
      'access-control-allow-headers': 'content-type', 'access-control-max-age': '600', vary: 'Origin',
    } : {});
    return res.end();
  }
  if (url.pathname === '/health') return send(res, 200, { ok: true, configured: !!auth }, origin);
  if (url.pathname === '/auth/kakao' && req.method === 'POST') {
    // X-Forwarded-For의 앞쪽 값은 보내는 쪽이 꾸밀 수 있어서, Render가 마지막에 붙인 IP를 씁니다.
    const ip = (req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').toString().split(',').pop().trim();
    if (limited(ip)) return send(res, 429, { error: 'too_many' }, origin);
    try {
      return send(res, 200, await handleKakao(await readJson(req)), origin);
    } catch (e) {
      console.error('kakao login failed:', e.message);
      return send(res, e.status || 500, { error: e.status === 401 ? 'kakao_invalid' : 'failed' }, origin);
    }
  }
  send(res, 404, { error: 'not_found' }, origin);
}).listen(Number(env.PORT) || 8080, () => console.log('lost-found auth server ready'));
