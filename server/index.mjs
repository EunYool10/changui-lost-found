// 창의경영고 분실물 센터 — 로그인·알림·계정 삭제 서버
// - 카카오 토큰(또는 웹의 인가 코드)을 확인하고 Firebase 로그인용 커스텀 토큰을 만들어 줍니다.
// - 새 메시지, 비슷한 물건, 문의 답변을 휴대폰 알림(FCM)으로 보냅니다.
// - 계정 삭제 요청을 받아 그 계정의 글·사진·보낸 메시지·문의와 계정을 지웁니다.
// - 서로 다른 3명이 대화를 신고하면 그 계정을 24시간 멈추고 관리자에게 알립니다.
// - 신고된 글·사진은 운영자만 보는 보관함(vault)에 남깁니다.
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
import { getFirestore, FieldValue, Timestamp } from 'firebase-admin/firestore';
import { getMessaging } from 'firebase-admin/messaging';

const env = process.env;
const ALLOWED = (env.ALLOWED_ORIGINS || 'https://eunyool10.github.io').split(',').map((s) => s.trim()).filter(Boolean);
const REDIRECT_PREFIX = 'https://eunyool10.github.io/changui-lost-found/';
// 보안 규칙의 isAdmin()과 같은 목록
const ADMINS = ['eunyool100208@gmail.com'];
const LEFT_NAME = '탈퇴한 사용자';

let auth = null;
let db = null;
let messaging = null;
try {
  initializeApp({ credential: cert(JSON.parse(env.FIREBASE_SERVICE_ACCOUNT || '{}')) });
  auth = getAuth();
  db = getFirestore();
  messaging = getMessaging();
} catch (e) {
  console.error('Firebase 서비스 계정을 읽지 못했어요:', e.message);
}

const fail = (status, message) => Object.assign(new Error(message), { status });

// 아주 단순한 요청 제한: 열쇠(IP 또는 계정)마다 1분에 max번
const hits = new Map();
function limited(key, max) {
  const now = Date.now();
  const list = (hits.get(key) || []).filter((t) => now - t < 60_000);
  list.push(now);
  hits.set(key, list);
  if (hits.size > 5000) hits.clear();
  return list.length > max;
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
    if (size > 16_384) throw fail(413, 'too large');
    chunks.push(c);
  }
  try { return JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}'); } catch { throw fail(400, 'bad json'); }
}

/** 앱이 보낸 Firebase 로그인 토큰을 확인합니다. */
async function caller(body) {
  if (!auth) throw fail(503, 'server not configured');
  if (typeof body.idToken !== 'string' || !body.idToken) throw fail(401, 'no token');
  try { return await auth.verifyIdToken(body.idToken); } catch { throw fail(401, 'bad token'); }
}
const isAdmin = (t) => t.email_verified === true && ADMINS.includes(t.email);
const idOk = (s) => typeof s === 'string' && /^[\w-]{1,300}$/.test(s);

// ---------------- 카카오 로그인 ----------------

async function kakaoTokenFromCode(code, redirectUri) {
  if (typeof redirectUri !== 'string' || !redirectUri.startsWith(REDIRECT_PREFIX)) throw fail(400, 'redirect');
  const form = new URLSearchParams({ grant_type: 'authorization_code', client_id: env.KAKAO_REST_API_KEY || '', redirect_uri: redirectUri, code });
  if (env.KAKAO_CLIENT_SECRET) form.set('client_secret', env.KAKAO_CLIENT_SECRET);
  const r = await fetch('https://kauth.kakao.com/oauth/token', { method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded;charset=utf-8' }, body: form });
  const j = await r.json().catch(() => ({}));
  if (!r.ok || !j.access_token) throw fail(401, 'kakao code');
  return j.access_token;
}

/** 이 토큰이 우리 카카오 앱에서 발급됐는지 확인하고 카카오 회원번호를 돌려줍니다. */
async function kakaoUserId(accessToken) {
  const info = await fetch('https://kapi.kakao.com/v1/user/access_token_info', { headers: { authorization: 'Bearer ' + accessToken } });
  const j = await info.json().catch(() => ({}));
  if (!info.ok || !j.id) throw fail(401, 'kakao token');
  if (String(j.app_id) !== String(env.KAKAO_APP_ID)) throw fail(401, 'other app');
  return String(j.id);
}

async function handleKakao(body) {
  if (!auth) throw fail(503, 'server not configured');
  let token = typeof body.accessToken === 'string' ? body.accessToken : '';
  if (!token && typeof body.code === 'string') token = await kakaoTokenFromCode(body.code, body.redirectUri);
  if (!token || token.length > 2000) throw fail(400, 'no token');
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

// ---------------- 알림 (FCM) ----------------

/** uid의 휴대폰들로 알림을 보냅니다. 더 이상 쓰지 않는 알림 주소는 지웁니다. */
async function push(uid, title, body, data) {
  // 영구 추방된 계정에는 알림도 보내지 않습니다. (앱 화면을 볼 수 없으니까)
  const ban = await db.collection('bans').doc(uid).get();
  if (ban.exists && (ban.get('level') || 'perm') === 'perm' && !ban.get('until')) return 0;
  const ref = db.collection('pushTokens').doc(uid);
  const snap = await ref.get();
  const tokens = snap.exists && Array.isArray(snap.get('tokens')) ? snap.get('tokens').filter((t) => typeof t === 'string') : [];
  if (!tokens.length) return 0;
  const res = await messaging.sendEachForMulticast({
    tokens,
    notification: { title: title.slice(0, 80), body: body.slice(0, 160) },
    data: Object.fromEntries(Object.entries(data).map(([k, v]) => [k, String(v)])),
    android: { priority: 'high', notification: { channelId: data.channel || 'chat', tag: data.tag || undefined } },
  });
  const bad = [];
  res.responses.forEach((r, i) => {
    const code = r.error && r.error.code;
    if (!r.success && (code === 'messaging/registration-token-not-registered' || code === 'messaging/invalid-registration-token')) bad.push(tokens[i]);
  });
  if (bad.length) await ref.update({ tokens: FieldValue.arrayRemove(...bad) }).catch(() => {});
  return res.successCount;
}

/** 새 메시지 알림: 보낸 사람이 부르면 상대에게 보냅니다. */
async function notifyMessage(t, body) {
  if (!idOk(body.chatId)) throw fail(400, 'chat');
  const chat = await db.collection('chats').doc(body.chatId).get();
  if (!chat.exists) throw fail(404, 'no chat');
  const c = chat.data();
  if (!Array.isArray(c.members) || !c.members.includes(t.uid)) throw fail(403, 'not member');
  if (c.blockedBy || (Array.isArray(c.leftBy) && c.leftBy.length) || c.lastSender !== t.uid) return { sent: 0 };
  const to = c.members.find((m) => m !== t.uid);
  const from = t.uid === c.ownerUid ? c.ownerName : c.guestName;
  const sent = await push(to, `${from} · ${c.itemName}`, c.lastText || '새 메시지가 왔어요.', { type: 'chat', chatId: body.chatId, tag: body.chatId, channel: 'chat' });
  return { sent };
}

// 비슷한 물건 찾기 (앱의 matches()와 같은 방식)
const words = (s) => String(s || '').toLowerCase().split(/[\s,./·()[\]-]+/).filter((w) => w.length >= 2);
const shared = (a, b) => { const r = words(b); return words(a).filter((x) => r.some((y) => x.includes(y) || y.includes(x))).length; };
function isoDay(s) { const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s || ''); return m ? Date.UTC(+m[1], +m[2] - 1, +m[3]) : null; }
function matchScore(target, o) {
  let score = 0;
  if (target.category && target.category === o.category) score += 2;
  score += 3 * shared(target.name, o.name);
  if (shared(target.place, o.place) > 0) score += 1;
  const lost = target.kind === 'lost' ? target : o, kept = target.kind === 'lost' ? o : target;
  const a = isoDay(lost.date), b = isoDay(kept.date);
  if (a !== null && b !== null) { const gap = Math.round((b - a) / 86400000); if (gap >= -1 && gap <= 14) score += 1; else if (gap < -1) score -= 3; }
  return score;
}
const kindLabel = (k) => (k === 'lost' ? '분실물' : '습득물');

/** 새 글이 올라오면 비슷한 반대쪽 글(분실물↔습득물)을 올린 사람에게 알립니다. */
async function notifyItem(t, body) {
  if (!idOk(body.itemId)) throw fail(400, 'item');
  const snap = await db.collection('items').doc(body.itemId).get();
  if (!snap.exists) throw fail(404, 'no item');
  const it = { id: snap.id, ...snap.data() };
  if (it.ownerUid !== t.uid) throw fail(403, 'not owner');
  const created = it.createdAt && it.createdAt.toMillis ? it.createdAt.toMillis() : 0;
  if (Date.now() - created > 10 * 60_000) return { sent: 0 }; // 방금 올린 글만
  const recent = await db.collection('items').orderBy('createdAt', 'desc').limit(200).get();
  const best = new Map(); // 글쓴이마다 가장 비슷한 글 하나
  for (const d of recent.docs) {
    const o = { id: d.id, ...d.data() };
    if (o.id === it.id || o.kind === it.kind || o.status !== 'open' || o.ownerUid === t.uid) continue;
    const s = matchScore(it, o);
    if (s < 3) continue;
    const prev = best.get(o.ownerUid);
    if (!prev || prev.s < s) best.set(o.ownerUid, { s, o });
  }
  const top = [...best.values()].sort((a, b) => b.s - a.s).slice(0, 5);
  let sent = 0;
  for (const { o } of top) {
    sent += await push(o.ownerUid, '비슷한 물건이 올라왔어요',
      `${kindLabel(it.kind)} '${it.name}'이(가) 올라왔어요. 내 ${kindLabel(o.kind)} '${o.name}'과 비슷해요.`,
      { type: 'item', itemId: it.id, tag: 'match-' + it.id, channel: 'match' });
  }
  return { sent };
}

// ---------------- 신고가 쌓이면 자동으로 잠시 제한 ----------------
// 최근 7일 동안 서로 다른 3명이 대화를 신고하면 그 계정의 글쓰기·채팅을 24시간 멈추고
// 관리자에게 알립니다. 관리자가 확인한 뒤 풀거나 더 무겁게 조치합니다.
// 거짓 신고로 남을 막지 못하게, 신고한 사람과 대상이 실제로 같은 대화방에 있고 대상이 그 방에서 메시지를 보낸 신고만 셉니다.
const AUTO_REPORTERS = 3;
const AUTO_WINDOW = 7 * 86_400_000;
const AUTO_HOURS = 24;
const AUTO_REASON = '여러 명이 대화를 신고해서 운영자가 확인할 때까지 24시간 동안 이용을 멈췄어요.';

const msOf = (t) => (t && typeof t.toMillis === 'function' ? t.toMillis() : 0);

/** 신고한 사람과 대상이 그 대화방에 함께 있고, 대상이 메시지를 보낸 적이 있는지 */
async function realChatReport(chatId, reporter, target) {
  if (!idOk(chatId)) return false;
  const chat = await db.collection('chats').doc(chatId).get();
  if (!chat.exists) return false;
  const members = chat.get('members');
  if (!Array.isArray(members) || !members.includes(reporter) || !members.includes(target)) return false;
  const sent = await chat.ref.collection('messages').where('sender', '==', target).limit(1).get();
  return !sent.empty;
}

async function notifyAdmins(title, body) {
  for (const email of ADMINS) {
    const u = await auth.getUserByEmail(email).catch(() => null);
    if (u) await push(u.uid, title, body, { type: 'admin', tag: 'admin-auto', channel: 'inquiry' }).catch(() => 0);
  }
}

// ---------------- 운영자 보관함 ----------------
// 신고된 글·사진과 탈퇴한 계정이 신고된 대화에 보낸 메시지를 운영자만 보는 보관함(vault)에 남깁니다.
// 앱(web/app/app.js)의 보관함 항목과 같은 모양입니다. 이미 보관된 항목은 처음 남긴 내용을 두고 이유만 더합니다.

/** 보관함에 항목을 만들거나, 이미 있으면 이유(whys)만 더합니다. */
async function vaultPut(id, entry) {
  const ref = db.collection('vault').doc(id);
  try {
    await ref.create({ ...entry, savedAt: FieldValue.serverTimestamp(), savedBy: 'server' });
  } catch (e) {
    if (e.code !== 6) throw e; // 6 = ALREADY_EXISTS
    await ref.update({ whys: FieldValue.arrayUnion(...entry.whys) });
  }
}

function msgEntry(chatId, c, m, msgId, why) {
  const image = typeof m.image === 'string' ? m.image : '';
  return {
    kind: m.type || 'text', cat: image ? 'photo' : 'message', hasImage: !!image, whys: [why],
    chatId, msgId, chatCreated: msOf(c.createdAt), itemId: c.itemId || '', itemName: c.itemName || '', itemKind: c.itemKind || '',
    sender: m.sender || '', senderName: m.sender === c.ownerUid ? c.ownerName || '' : m.sender === c.guestUid ? c.guestName || '' : '',
    text: m.text || '', image, at: msOf(m.at), hiddenByReport: m.hidden === true,
  };
}

/** 신고된 글(사진 포함) 또는 신고된 채팅 사진을 보관함에 남깁니다. */
async function saveEvidence(r) {
  const photoMsg = typeof r.detail === 'string' && r.detail.startsWith('사진 신고: ') ? r.detail.slice(7).trim() : '';
  if (r.chatId && photoMsg) {
    if (!idOk(r.chatId) || !idOk(photoMsg)) return;
    const chat = await db.collection('chats').doc(r.chatId).get();
    const msg = await db.collection('chats').doc(r.chatId).collection('messages').doc(photoMsg).get();
    if (!chat.exists || !msg.exists) return;
    await vaultPut(`m_${r.chatId}_${photoMsg}`, msgEntry(r.chatId, chat.data(), msg.data(), photoMsg, 'reported'));
  } else if (!r.chatId && idOk(r.itemId)) {
    const item = await db.collection('items').doc(r.itemId).get();
    if (!item.exists) return;
    const x = item.data();
    let image = '';
    if (x.hasPhoto) {
      const p = await item.ref.collection('photo').doc('main').get();
      image = p.exists && typeof p.get('data') === 'string' ? p.get('data') : '';
    }
    const lost = x.kind === 'lost';
    const text = [x.place && `${lost ? '잃어버린 곳' : '주운 곳'}: ${x.place}`, x.date && `${lost ? '잃어버린 날' : '주운 날'}: ${x.date}`,
      x.storage && `맡긴 곳: ${x.storage}`, x.detail && `특징: ${x.detail}`].filter(Boolean).join('\n');
    await vaultPut('i_' + item.id, {
      kind: 'item', cat: 'item', hasImage: !!image, whys: ['reported'], itemId: item.id, itemName: x.name || '', itemKind: x.kind || '',
      sender: x.ownerUid || '', senderName: x.ownerName || '', text, image, at: msOf(x.createdAt),
      item: { category: x.category || '', place: x.place || '', date: x.date || '', storage: x.storage || '', detail: x.detail || '', status: x.status || '' },
    });
  }
}

/** 신고한 사람이 신고 직후에 부릅니다. 신고된 내용을 보관함에 남기고, 조건이 맞으면 대상의 이용을 24시간 멈춥니다. */
async function checkReports(t, body) {
  if (!idOk(body.reportId)) throw fail(400, 'report');
  const rep = await db.collection('abuseReports').doc(body.reportId).get();
  if (!rep.exists) throw fail(404, 'no report');
  const r = rep.data();
  if (r.reporterUid !== t.uid) throw fail(403, 'not reporter');
  // 신고한 뒤에 글이나 사진이 지워져도 운영자가 확인할 수 있게 남깁니다. (실패해도 신고 처리는 계속)
  await saveEvidence(r).catch((e) => console.error('evidence failed:', e.message));
  const target = r.targetUid;
  if (!idOk(target) || target === t.uid || !r.chatId) return { action: 'none' };
  // 관리자 계정은 자동으로 막지 않습니다.
  const targetUser = await auth.getUser(target).catch(() => null);
  if (targetUser && targetUser.emailVerified && ADMINS.includes(targetUser.email)) return { action: 'none' };
  // 이미 제한 중이면 그대로 둡니다.
  const banRef = db.collection('bans').doc(target);
  const ban = await banRef.get();
  if (ban.exists && (!ban.get('until') || msOf(ban.get('until')) > Date.now())) return { action: 'none' };
  // 지난번 자동 제한 뒤에 들어온 신고만 셉니다. (같은 신고로 다시 막지 않게)
  const sancRef = db.collection('sanctions').doc(target);
  const sanc = await sancRef.get();
  const log = sanc.exists && Array.isArray(sanc.get('log')) ? sanc.get('log') : [];
  const lastAuto = log.filter((x) => x && x.kind === 'auto').reduce((m, x) => Math.max(m, Number(x.at) || 0), 0);
  const since = Math.max(Date.now() - AUTO_WINDOW, lastAuto);
  const reports = await db.collection('abuseReports').where('targetUid', '==', target).get();
  const reporters = new Set();
  for (const d of reports.docs) {
    const x = d.data();
    if (x.status === 'done' || !x.reporterUid || x.reporterUid === target || !x.chatId || reporters.has(x.reporterUid)) continue;
    if (msOf(x.at) <= since) continue;
    if (await realChatReport(x.chatId, x.reporterUid, target)) reporters.add(x.reporterUid);
    if (reporters.size >= AUTO_REPORTERS) break;
  }
  if (reporters.size < AUTO_REPORTERS) return { action: 'none' };
  const now = Date.now();
  const batch = db.batch();
  batch.set(banRef, { reason: AUTO_REASON, at: FieldValue.serverTimestamp(), by: 'auto', level: 'auto', until: Timestamp.fromMillis(now + AUTO_HOURS * 3_600_000) });
  batch.set(sancRef, { log: [...log.slice(-49), { kind: 'auto', reason: `서로 다른 ${reporters.size}명이 신고함`, at: now, by: 'auto' }], at: FieldValue.serverTimestamp() });
  await batch.commit();
  console.log('auto restricted', target.slice(0, 6), reporters.size);
  await notifyAdmins('자동으로 이용을 멈춘 계정이 있어요', `서로 다른 ${reporters.size}명이 신고한 계정을 24시간 멈췄어요. 관리자 페이지에서 확인해 주세요.`);
  return { action: 'restricted' };
}

/** 관리자가 문의에 답하면 문의한 사람에게 알립니다. */
async function notifyInquiry(t, body) {
  if (!isAdmin(t)) throw fail(403, 'not admin');
  if (!idOk(body.inquiryId)) throw fail(400, 'inquiry');
  const snap = await db.collection('inquiries').doc(body.inquiryId).get();
  if (!snap.exists) throw fail(404, 'no inquiry');
  const q = snap.data();
  const sent = await push(q.uid, '문의에 답변이 왔어요', q.answer || '앱에서 답변을 확인해 주세요.', { type: 'inquiry', inquiryId: snap.id, tag: 'inquiry-' + snap.id, channel: 'inquiry' });
  return { sent };
}

// ---------------- 계정 삭제 ----------------

async function commitAll(ops) {
  for (let i = 0; i < ops.length; i += 400) {
    const batch = db.batch();
    for (const op of ops.slice(i, i + 400)) op(batch);
    await batch.commit();
  }
}

/** 계정의 글·사진·보낸 메시지·문의·기록과 계정을 지웁니다. 대화방에는 '탈퇴한 사용자'로 남습니다. */
async function deleteAccount(t, body) {
  let target = t.uid;
  if (body.targetUid !== undefined) {
    if (!isAdmin(t)) throw fail(403, 'not admin');
    if (!idOk(body.targetUid)) throw fail(400, 'target');
    target = body.targetUid;
  }
  const ops = [];
  const counts = { items: 0, messages: 0, chats: 0, inquiries: 0 };
  // 글과 사진
  const items = await db.collection('items').where('ownerUid', '==', target).get();
  for (const d of items.docs) {
    ops.push((b) => b.delete(d.ref.collection('photo').doc('main')));
    ops.push((b) => b.delete(d.ref));
    counts.items++;
  }
  // 대화: 내가 보낸 메시지는 지우고, 대화방에는 '탈퇴한 사용자'로 남김
  // 신고가 들어온 대화라면 지우기 전에 그 메시지를 운영자 보관함에 남깁니다. (신고 처리를 위해)
  const chats = await db.collection('chats').where('members', 'array-contains', target).get();
  for (const c of chats.docs) {
    const msgs = await c.ref.collection('messages').where('sender', '==', target).get();
    if (msgs.size && (await db.collection('reportedChats').doc(c.id).get()).exists) {
      for (const m of msgs.docs) await vaultPut(`m_${c.id}_${m.id}`, msgEntry(c.id, c.data(), m.data(), m.id, 'account'));
    }
    for (const m of msgs.docs) { ops.push((b) => b.delete(m.ref)); counts.messages++; }
    const x = c.data();
    const update = { leftBy: FieldValue.arrayUnion(target) };
    if (x.ownerUid === target) update.ownerName = LEFT_NAME;
    if (x.guestUid === target) update.guestName = LEFT_NAME;
    if (x.lastSender === target) update.lastText = '';
    ops.push((b) => b.update(c.ref, update));
    counts.chats++;
  }
  // 문의
  const inq = await db.collection('inquiries').where('uid', '==', target).get();
  for (const d of inq.docs) { ops.push((b) => b.delete(d.ref)); counts.inquiries++; }
  // 내가 한 신고는 남기되 누가 했는지는 지움
  const reps = await db.collection('abuseReports').where('reporterUid', '==', target).get();
  for (const d of reps.docs) ops.push((b) => b.update(d.ref, { reporterUid: '' }));
  // 카카오 연결
  const links = await db.collection('kakaoLinks').where('uid', '==', target).get();
  for (const d of links.docs) ops.push((b) => b.delete(d.ref));
  // 기록
  for (const col of ['limits', 'consents', 'pushTokens', 'bans', 'sanctions']) ops.push((b) => b.delete(db.collection(col).doc(target)));
  await commitAll(ops);
  await auth.deleteUser(target).catch((e) => { if (e.code !== 'auth/user-not-found') throw e; });
  console.log('account deleted', target.slice(0, 6), JSON.stringify(counts));
  return { ok: true, ...counts };
}

// ---------------- 서버 ----------------

const ROUTES = {
  '/auth/kakao': { ipMax: 20, run: (body) => handleKakao(body) },
  '/notify/message': { ipMax: 120, uidMax: 60, auth: true, run: notifyMessage },
  '/notify/item': { ipMax: 30, uidMax: 10, auth: true, run: notifyItem },
  '/notify/inquiry': { ipMax: 30, uidMax: 30, auth: true, run: notifyInquiry },
  '/report/check': { ipMax: 30, uidMax: 20, auth: true, run: checkReports },
  '/account/delete': { ipMax: 10, uidMax: 3, auth: true, run: deleteAccount },
};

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
  const route = ROUTES[url.pathname];
  if (!route || req.method !== 'POST') return send(res, 404, { error: 'not_found' }, origin);
  // X-Forwarded-For의 앞쪽 값은 보내는 쪽이 꾸밀 수 있어서, Render가 마지막에 붙인 IP를 씁니다.
  const ip = (req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').toString().split(',').pop().trim();
  if (limited(url.pathname + '|' + ip, route.ipMax)) return send(res, 429, { error: 'too_many' }, origin);
  try {
    const body = await readJson(req);
    if (!route.auth) return send(res, 200, await route.run(body), origin);
    const t = await caller(body);
    if (limited(url.pathname + '|' + t.uid, route.uidMax)) return send(res, 429, { error: 'too_many' }, origin);
    return send(res, 200, await route.run(t, body), origin);
  } catch (e) {
    console.error(url.pathname, 'failed:', e.message);
    const status = e.status || 500;
    return send(res, status, { error: url.pathname === '/auth/kakao' && status === 401 ? 'kakao_invalid' : status === 401 ? 'unauthorized' : 'failed' }, origin);
  }
}).listen(Number(env.PORT) || 8080, () => console.log('lost-found server ready'));
