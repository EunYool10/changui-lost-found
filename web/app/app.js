// 창의경영고 분실물 센터 — 웹 버전 (Android 앱과 같은 서버를 씁니다)
import { firebaseConfig } from './config.js';
import { initializeApp } from 'https://www.gstatic.com/firebasejs/12.19.0/firebase-app.js';
import { getAuth, onAuthStateChanged, signInAnonymously } from 'https://www.gstatic.com/firebasejs/12.19.0/firebase-auth.js';
import {
  initializeFirestore, persistentLocalCache, persistentMultipleTabManager, memoryLocalCache,
  collection, doc, query, orderBy, limit, limitToLast, where, onSnapshot, getDoc, setDoc, updateDoc,
  writeBatch, serverTimestamp, arrayUnion, arrayRemove, addDoc,
} from 'https://www.gstatic.com/firebasejs/12.19.0/firebase-firestore.js';

const VERSION = '2.0';
const ITEM_LIMIT = 150;
const CATEGORIES = ['학용품', '전자기기', '의류', '가방', '지갑·카드', '액세서리', '도서·교재', '체육용품', '기타'];
const STORAGES = ['교무실', '담임 선생님', '행정실', '학생부', '직접 보관 중'];
const REASONS = ['욕설·비하', '거짓 정보·사기', '개인정보를 물어봄', '광고·도배', '기타'];
const HOMEPAGE = 'https://cem-h.goegm.kr/cem-h/main.do';
const MAX_PHOTO = 700000, MAX_THUMB = 30000, MAX_CHAT_PHOTO = 600000;

// ---------- Firebase ----------
const fbApp = initializeApp(firebaseConfig);
const auth = getAuth(fbApp);
let db;
try {
  db = initializeFirestore(fbApp, { localCache: persistentLocalCache({ tabManager: persistentMultipleTabManager() }) });
} catch {
  db = initializeFirestore(fbApp, { localCache: memoryLocalCache() });
}

// ---------- 상태 ----------
const S = { uid: null, items: [], itemsLoaded: false, chats: [], problem: null, unsubItems: null, unsubChats: null };
const listState = { lost: { cat: '', resolved: false, q: '', search: false }, found: { cat: '', resolved: false, q: '', search: false } };
let current = null; // 지금 화면 { refresh(), cleanup(), dirty() }
const stack = [];

const store = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); } catch { /* 사생활 보호 모드 */ } },
};
function nickname() {
  let n = store.get('lf_nick');
  if (!n) { n = '익명' + (1000 + Math.floor(Math.random() * 9000)); store.set('lf_nick', n); }
  return n;
}

// ---------- 아이콘 ----------
const P = {
  home: 'M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z',
  box: 'M20,2H4C3,2 2,2.9 2,4v3.01c0,0.72 0.43,1.34 1,1.69V20c0,1.1 1.1,2 2,2h14c0.9,0 2,-0.9 2,-2V8.7c0.57,-0.35 1,-0.97 1,-1.69V4C22,2.9 21,2 20,2zM15,14H9v-2h6V14zM20,7H4V4l16,0V7z',
  search: 'M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z',
  chat: 'M20,2H4c-1.1,0 -1.99,0.9 -1.99,2L2,22l4,-4h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM6,9h12v2H6V9zM14,14H6v-2h8v2zM18,8H6V6h12v2z',
  person: 'M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z',
  back: 'M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z',
  menu: 'M3,18h18v-2H3v2zM3,13h18v-2H3v2zM3,6v2h18V6H3z',
  chev: 'M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z',
  camera: 'M8.8,12a3.2,3.2 0,1 0,6.4 0a3.2,3.2 0,1 0,-6.4 0M9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5z',
  image: 'M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z',
  megaphone: 'M18,11v2h4v-2h-4zM16,17.61c0.96,0.71 2.21,1.65 3.2,2.39 0.4,-0.53 0.8,-1.07 1.2,-1.6 -0.99,-0.74 -2.24,-1.68 -3.2,-2.4 -0.4,0.54 -0.8,1.08 -1.2,1.61zM20.4,5.6c-0.4,-0.53 -0.8,-1.07 -1.2,-1.6 -0.99,0.74 -2.24,1.68 -3.2,2.4 0.4,0.53 0.8,1.07 1.2,1.6 0.96,-0.72 2.21,-1.65 3.2,-2.4zM4,9c-1.1,0 -2,0.9 -2,2v2c0,1.1 0.9,2 2,2h1v4h2v-4h1l5,3V6L8,9H4zM15.5,12c0,-1.33 -0.58,-2.53 -1.5,-3.35v6.69c0.92,-0.81 1.5,-2.01 1.5,-3.34z',
  info: 'M11,7h2v2h-2zM11,11h2v6h-2zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z',
  addbox: 'M19,3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zM17,13h-4v4h-2v-4H7v-2h4V7h2v4h4v2z',
};
const icon = (name, cls = '') => `<svg viewBox="0 0 24 24" class="${cls}" aria-hidden="true"><path d="${P[name]}"/></svg>`;
const WALLET = `<svg class="ill" viewBox="0 0 132 96" aria-hidden="true">
  <ellipse cx="70" cy="88" rx="52" ry="6" fill="#0B2A55" fill-opacity=".1"/>
  <g transform="rotate(-14 62 40)"><rect x="24" y="14" width="68" height="46" rx="6" fill="#fff"/><rect x="24" y="22" width="68" height="8" fill="#F4B740"/>
  <rect x="32" y="36" width="14" height="16" fill="#C9D6EA"/><rect x="52" y="38" width="30" height="4" fill="#DDE5F1"/><rect x="52" y="46" width="22" height="4" fill="#DDE5F1"/></g>
  <rect x="18" y="40" width="104" height="48" rx="10" fill="#3A74E0"/><rect x="78" y="52" width="48" height="26" rx="6" fill="#2C5DC2"/><circle cx="111" cy="65" r="5" fill="#BFD3F7"/></svg>`;

// ---------- 도구 ----------
const $ = (sel, el = document) => el.querySelector(sel);
const view = $('#view');
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const safeId = (s) => /^[\w-]{1,200}$/.test(s || '') ? s : '';
const isB64 = (s) => typeof s === 'string' && s.length > 0 && /^[A-Za-z0-9+/]+={0,2}$/.test(s);
const ms = (t) => (t && typeof t.toMillis === 'function' ? t.toMillis() : Date.now());

const blobUrls = new Map();
function photoUrl(key, b64) {
  if (!isB64(b64)) return '';
  if (blobUrls.has(key)) return blobUrls.get(key);
  const bin = atob(b64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  const url = URL.createObjectURL(new Blob([bytes], { type: 'image/jpeg' }));
  blobUrls.set(key, url);
  return url;
}
function thumbHtml(key, b64, extra = '') {
  const url = photoUrl(key, b64);
  return url ? `<div class="thumb ${extra}" style="background-image:url('${url}')"></div>`
    : `<div class="thumb none ${extra}">${icon('image')}</div>`;
}

let toastTimer;
function toast(text) {
  const t = $('#toast');
  t.textContent = text;
  t.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.remove('show'), 2400);
}

/** 버튼이 있는 대화상자. 누른 버튼의 key(바깥을 누르면 null)를 돌려줍니다. */
function dialog({ title = '', text = '', body = '', actions = [['ok', '확인', 'primary']], onOpen }) {
  return new Promise((resolve) => {
    const bg = document.createElement('div');
    bg.className = 'dialog-bg';
    bg.innerHTML = `<div class="dialog" role="dialog" aria-modal="true">
      ${title ? `<h3>${esc(title)}</h3>` : ''}${text ? `<p>${esc(text)}</p>` : ''}${body}
      <div class="acts">${actions.map(([k, label, kind]) => `<button class="text-btn" data-k="${k}" style="${kind === 'danger' ? 'color:var(--danger)' : kind === 'muted' ? 'color:var(--text2)' : ''}">${esc(label)}</button>`).join('')}</div></div>`;
    const close = (k) => { bg.remove(); document.removeEventListener('keydown', onKey); resolve(k); };
    const onKey = (e) => { if (e.key === 'Escape') close(null); };
    bg.addEventListener('click', (e) => {
      if (e.target === bg) return close(null);
      const b = e.target.closest('[data-k]');
      if (!b) return;
      if (b.dataset.k !== 'cancel' && onOpen && onOpen.validate && !onOpen.validate(bg, b.dataset.k)) return;
      close(b.dataset.k);
    });
    document.addEventListener('keydown', onKey);
    document.body.appendChild(bg);
    if (onOpen && onOpen.init) onOpen.init(bg);
    const first = bg.querySelector('input, textarea, select, button');
    if (first) first.focus();
  });
}

function showPhoto(url) {
  if (!url) return;
  const v = document.createElement('div');
  v.className = 'viewer';
  v.innerHTML = `<img src="${url}" alt="사진, 누르면 닫혀요">`;
  v.addEventListener('click', () => v.remove());
  document.body.appendChild(v);
}

// ---------- 날짜 ----------
const DAYS = '일월화수목금토';
function parseIso(s) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s || '');
  if (!m) return null;
  const d = new Date(+m[1], +m[2] - 1, +m[3], 12);
  return d.getMonth() === +m[2] - 1 ? d : null;
}
const pad = (n) => String(n).padStart(2, '0');
const isoOf = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const todayIso = () => isoOf(new Date());
function fullDate(iso) {
  const d = parseIso(iso);
  return d ? `${d.getFullYear()}년 ${d.getMonth() + 1}월 ${d.getDate()}일 (${DAYS[d.getDay()]})` : (iso || '');
}
function briefDate(iso) {
  const d = parseIso(iso);
  if (!d) return iso || '';
  return d.getFullYear() === new Date().getFullYear() ? `${d.getMonth() + 1}월 ${d.getDate()}일` : `${d.getFullYear()}. ${d.getMonth() + 1}. ${d.getDate()}.`;
}
const briefMs = (t) => briefDate(isoOf(new Date(t)));
function clock(t) {
  const d = new Date(t);
  const h = d.getHours();
  return `${h < 12 ? '오전' : '오후'} ${h % 12 === 0 ? 12 : h % 12}:${pad(d.getMinutes())}`;
}
const timeLabel = (t) => (isoOf(new Date(t)) === todayIso() ? clock(t) : briefMs(t));
function daysBetween(a, b) {
  const x = parseIso(a), y = parseIso(b);
  return x && y ? Math.round((y - x) / 86400000) : null;
}

// ---------- 모델 ----------
function itemFrom(d) {
  const x = d.data({ serverTimestamps: 'estimate' }) || {};
  return {
    id: d.id, ownerUid: x.ownerUid || '', ownerName: x.ownerName || '', kind: x.kind === 'found' ? 'found' : 'lost',
    name: x.name || '', category: x.category || '', place: x.place || '', date: x.date || '', storage: x.storage || '',
    detail: x.detail || '', status: x.status === 'resolved' ? 'resolved' : 'open', thumb: x.thumb || '',
    hasPhoto: !!x.hasPhoto, createdAt: ms(x.createdAt), updatedAt: ms(x.updatedAt), resolvedAt: x.resolvedAt || 0,
  };
}
function chatFrom(d) {
  const x = d.data({ serverTimestamps: 'estimate' }) || {};
  return {
    id: d.id, itemId: x.itemId || '', itemName: x.itemName || '', itemKind: x.itemKind === 'found' ? 'found' : 'lost',
    itemThumb: x.itemThumb || '', ownerUid: x.ownerUid || '', ownerName: x.ownerName || '', guestUid: x.guestUid || '',
    guestName: x.guestName || '', lastText: x.lastText || '', lastSender: x.lastSender || '', lastAt: ms(x.lastAt),
    ownerReadAt: ms(x.ownerReadAt), guestReadAt: ms(x.guestReadAt), blockedBy: x.blockedBy || '',
    leftBy: Array.isArray(x.leftBy) ? x.leftBy : [],
  };
}
const isLost = (r) => r.kind === 'lost';
const kindLabel = (k) => (k === 'lost' ? '분실물' : '습득물');
const statusLabel = (r) => (isLost(r) ? (r.status === 'resolved' ? '찾음' : '찾는 중') : (r.status === 'resolved' ? '돌려줌' : '보관 중'));
const placeTitle = (r) => (isLost(r) ? '잃어버린 곳' : '주운 곳');
const dateTitle = (r) => (isLost(r) ? '잃어버린 날' : '주운 날');
const isOwnerOf = (c) => c.ownerUid === S.uid;
const otherName = (c) => (isOwnerOf(c) ? c.guestName : c.ownerName);
const otherUid = (c) => (isOwnerOf(c) ? c.guestUid : c.ownerUid);
const myReadField = (c) => (isOwnerOf(c) ? 'ownerReadAt' : 'guestReadAt');
const isUnread = (c) => c.lastSender && c.lastSender !== S.uid && c.lastAt > (isOwnerOf(c) ? c.ownerReadAt : c.guestReadAt);
const myRole = (c) => (isOwnerOf(c) ? (c.itemKind === 'lost' ? '잃어버린 사람' : '주운 사람') : (c.itemKind === 'lost' ? '주운 사람' : '주인'));
const findItem = (id) => S.items.find((r) => r.id === id) || null;

function matches(target) {
  const words = (s) => (s || '').toLowerCase().split(/[\s,./·()[\]-]+/).filter((w) => w.length >= 2);
  const shared = (a, b) => { const r = words(b); return words(a).filter((x) => r.some((y) => x.includes(y) || y.includes(x))).length; };
  const out = [];
  for (const o of S.items) {
    if (o.id === target.id || o.kind === target.kind || o.status === 'resolved') continue;
    let score = 0;
    if (target.category && target.category === o.category) score += 2;
    score += 3 * shared(target.name, o.name);
    if (shared(target.place, o.place) > 0) score += 1;
    const lost = isLost(target) ? target : o, kept = isLost(target) ? o : target;
    const gap = daysBetween(lost.date, kept.date);
    if (gap !== null) { if (gap >= -1 && gap <= 14) score += 1; else if (gap < -1) score -= 3; }
    if (score >= 3) out.push([score, o]);
  }
  return out.sort((a, b) => b[0] - a[0]).slice(0, 5).map((x) => x[1]);
}

// ---------- 서버 ----------
onAuthStateChanged(auth, (user) => {
  if (user) {
    S.uid = user.uid;
    startListeners();
    refresh();
  } else {
    signInAnonymously(auth).catch(() => {
      S.problem = '서버에 연결하지 못했어요. 인터넷 연결을 확인한 뒤 새로고침해 주세요.';
      refresh();
    });
  }
});

function startListeners() {
  if (!S.unsubItems) {
    S.unsubItems = onSnapshot(query(collection(db, 'items'), orderBy('createdAt', 'desc'), limit(ITEM_LIMIT)), (snap) => {
      S.items = snap.docs.map(itemFrom);
      S.itemsLoaded = true;
      S.problem = null;
      refresh();
    }, () => { S.problem = '목록을 불러오지 못했어요. 인터넷 연결을 확인해 주세요.'; refresh(); });
  }
  if (!S.unsubChats) {
    S.unsubChats = onSnapshot(query(collection(db, 'chats'), where('members', 'array-contains', S.uid)), (snap) => {
      S.chats = snap.docs.map(chatFrom).filter((c) => !c.leftBy.includes(S.uid)).sort((a, b) => b.lastAt - a.lastAt);
      refresh();
    });
  }
}

const fail = (msg) => () => toast(msg);

function saveItem(r, isNew, photo) {
  const ref = doc(db, 'items', r.id);
  const data = {
    ownerName: r.ownerName, kind: r.kind, name: r.name, category: r.category, place: r.place, date: r.date,
    storage: r.storage, detail: r.detail, status: r.status, thumb: r.thumb, hasPhoto: r.hasPhoto,
    resolvedAt: r.resolvedAt || 0, updatedAt: serverTimestamp(),
  };
  const batch = writeBatch(db);
  if (isNew) batch.set(ref, { ...data, ownerUid: S.uid, createdAt: serverTimestamp() });
  else batch.update(ref, data);
  const photoRef = doc(db, 'items', r.id, 'photo', 'main');
  if (photo === '') batch.delete(photoRef);
  else if (photo) batch.set(photoRef, { data: photo });
  batch.commit().catch(fail('저장하지 못했어요. 다시 시도해 주세요.'));
}
function setResolved(r, resolved) {
  updateDoc(doc(db, 'items', r.id), { status: resolved ? 'resolved' : 'open', resolvedAt: resolved ? Date.now() : 0, updatedAt: serverTimestamp() })
    .catch(fail('상태를 바꾸지 못했어요.'));
}
function deleteItem(r) {
  const batch = writeBatch(db);
  batch.delete(doc(db, 'items', r.id, 'photo', 'main'));
  batch.delete(doc(db, 'items', r.id));
  batch.commit().catch(fail('삭제하지 못했어요.'));
}
async function openChat(item) {
  const id = `${item.id}_${S.uid}`;
  const ref = doc(db, 'chats', id);
  const d = await getDoc(ref);
  if (d.exists()) {
    if ((d.data().leftBy || []).includes(S.uid)) updateDoc(ref, { leftBy: arrayRemove(S.uid) }).catch(() => {});
    return id;
  }
  setDoc(ref, {
    itemId: item.id, itemName: item.name, itemKind: item.kind, itemThumb: item.thumb, ownerUid: item.ownerUid,
    ownerName: item.ownerName, guestUid: S.uid, guestName: nickname(), members: [item.ownerUid, S.uid],
    createdAt: serverTimestamp(), lastText: '', lastSender: '', lastAt: serverTimestamp(),
    ownerReadAt: serverTimestamp(), guestReadAt: serverTimestamp(), blockedBy: '', leftBy: [],
  }).catch(fail('대화방을 만들지 못했어요.'));
  return id;
}
function preview(type, text) {
  if (type === 'image') return '사진';
  if (type === 'meet') return ('약속: ' + text.replace('\n', ' ')).slice(0, 100);
  return text.slice(0, 100);
}
function send(c, type, text, image) {
  const ref = doc(db, 'chats', c.id);
  const batch = writeBatch(db);
  batch.set(doc(collection(ref, 'messages')), { sender: S.uid, type, text, image, at: serverTimestamp() });
  batch.update(ref, { lastText: preview(type, text), lastSender: S.uid, lastAt: serverTimestamp(), [myReadField(c)]: serverTimestamp() });
  batch.commit().catch(fail('메시지를 보내지 못했어요.'));
}
function report(targetUid, itemId, chatId, reason) {
  addDoc(collection(db, 'abuseReports'), { reporterUid: S.uid, targetUid, itemId, chatId, reason, detail: '', at: serverTimestamp() })
    .catch(fail('신고를 보내지 못했어요.'));
}

// ---------- 사진 ----------
async function readImage(file) {
  try {
    return await createImageBitmap(file, { imageOrientation: 'from-image' });
  } catch {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.src = url;
    await img.decode();
    return img;
  }
}
function toB64(canvas, maxChars) {
  let c = canvas;
  for (let round = 0; round < 3; round++) {
    for (const q of [0.82, 0.7, 0.58, 0.46]) {
      const s = c.toDataURL('image/jpeg', q).split(',')[1] || '';
      if (s && s.length <= maxChars) return s;
    }
    const n = document.createElement('canvas');
    n.width = Math.round(c.width * 0.75);
    n.height = Math.round(c.height * 0.75);
    n.getContext('2d').drawImage(c, 0, 0, n.width, n.height);
    c = n;
  }
  return '';
}
async function prepareImage(file, maxChars) {
  const img = await readImage(file);
  const w0 = img.width, h0 = img.height;
  const scale = Math.min(1, 1024 / Math.max(w0, h0));
  const c = document.createElement('canvas');
  c.width = Math.round(w0 * scale);
  c.height = Math.round(h0 * scale);
  const g = c.getContext('2d');
  g.fillStyle = '#fff';
  g.fillRect(0, 0, c.width, c.height);
  g.drawImage(img, 0, 0, c.width, c.height);
  const side = Math.min(c.width, c.height);
  const t = document.createElement('canvas');
  t.width = t.height = Math.min(200, side);
  t.getContext('2d').drawImage(c, (c.width - side) / 2, (c.height - side) / 2, side, side, 0, 0, t.width, t.height);
  return { full: toB64(c, maxChars), thumb: toB64(t, MAX_THUMB) };
}
function pickFile() {
  return new Promise((resolve) => {
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = 'image/*';
    input.addEventListener('change', () => resolve(input.files && input.files[0] ? input.files[0] : null));
    input.click();
  });
}

// ---------- 공유 ----------
function shareText(r) {
  const lines = [`[창의경영고 분실물 센터] ${kindLabel(r.kind)} ${isLost(r) ? '신고' : '등록'}`];
  const add = (k, v) => { if (v) lines.push(`${k}: ${v}`); };
  add('물건명', r.name); add('종류', r.category); add(placeTitle(r), r.place); add(dateTitle(r), fullDate(r.date));
  if (!isLost(r)) add('맡긴 곳', r.storage);
  add('특징', r.detail); add('상태', statusLabel(r)); add('올린 사람', r.ownerName);
  lines.push(location.href.split('#')[0] + '#/item/' + r.id);
  return lines.join('\n');
}
async function share(r, photoB64) {
  const text = shareText(r);
  try {
    if (navigator.share) {
      const data = { title: `창의경영고 ${kindLabel(r.kind)} - ${r.name}`, text };
      if (photoB64 && navigator.canShare) {
        const blob = await (await fetch(photoUrl('share' + r.id, photoB64))).blob();
        const file = new File([blob], 'item.jpg', { type: 'image/jpeg' });
        if (navigator.canShare({ files: [file] })) data.files = [file];
      }
      await navigator.share(data);
      return;
    }
  } catch (e) {
    if (e && e.name === 'AbortError') return;
  }
  try {
    await navigator.clipboard.writeText(text);
    toast('내용을 복사했어요. 메신저에 붙여 넣어 보내 주세요.');
  } catch {
    toast('공유할 수 없어요.');
  }
}

// ---------- 틀: 앱 바, 탭 ----------
const TABS = [['#/', '홈', 'home'], ['#/found', '습득물', 'box'], ['#/lost', '분실물', 'search'], ['#/chats', '채팅', 'chat'], ['#/me', '이용 방법', 'info']];
function renderNav() {
  const hash = location.hash || '#/';
  const active = TABS.find(([h]) => h !== '#/' && hash.startsWith(h))?.[0] || (TABS.some(([h]) => h === hash) ? hash : '');
  const unread = S.chats.some(isUnread);
  const links = TABS.map(([h, label, ic]) => `<a href="${h}" data-nav class="${active === h ? 'on' : ''}" ${active === h ? 'aria-current="page"' : ''}>${icon(ic)}<span>${label}</span>${h === '#/chats' && unread ? '<i class="dot"></i>' : ''}</a>`).join('');
  $('#tabbar').innerHTML = links;
  $('#rail').innerHTML = `<div class="brand"><img src="../icons/icon-192.png" alt=""><span>창의경영고<br>분실물 센터</span></div>${links}
    <a class="btn primary write" href="#/new/lost" data-nav style="color:#fff;justify-content:center">분실물 신고</a>
    <a class="btn secondary" href="#/new/found" data-nav style="margin-top:8px;justify-content:center">습득물 등록</a>`;
}

function setBar({ title, back = false, right = '' }) {
  $('#bar-title').textContent = title;
  document.title = title === '창의경영고 분실물 센터' ? title : `${title} · 창의경영고 분실물 센터`;
  $('#bar-left').innerHTML = back ? `<button class="icon-btn" id="bar-back" aria-label="뒤로">${icon('back')}</button>` : '';
  $('#bar-right').innerHTML = right;
  if (back) $('#bar-back').onclick = typeof back === 'function' ? back : goBack;
}
function goBack() {
  if (stack.length > 1) history.back();
  else location.replace('#/');
}

// 작성 중에 다른 화면으로 가려고 하면 한 번 묻습니다.
document.addEventListener('click', async (e) => {
  const a = e.target.closest('a[data-nav]');
  if (!a || !current || !current.dirty || !current.dirty()) return;
  e.preventDefault();
  const k = await dialog({ text: '작성 중인 내용을 지우고 나갈까요?', actions: [['cancel', '계속 작성', 'muted'], ['go', '나가기', 'danger']] });
  if (k === 'go') { current.dirty = null; location.hash = a.getAttribute('href'); }
});
window.addEventListener('beforeunload', (e) => {
  if (current && current.dirty && current.dirty()) { e.preventDefault(); e.returnValue = ''; }
});

// ---------- 라우터 ----------
const ROUTES = [
  [/^#?\/?$/, () => homeView()],
  [/^#\/found$/, () => listView('found')],
  [/^#\/lost$/, () => listView('lost')],
  [/^#\/chats$/, () => chatsView()],
  [/^#\/me$/, () => meView()],
  [/^#\/item\/([\w-]+)$/, (m) => itemView(m[1])],
  [/^#\/new\/(lost|found)$/, (m) => formView(m[1], null)],
  [/^#\/edit\/([\w-]+)$/, (m) => formView(null, m[1])],
  [/^#\/chat\/([\w-]+)$/, (m) => chatView(m[1])],
];
function route() {
  const hash = location.hash || '#/';
  if (stack.length > 1 && stack[stack.length - 2] === hash) stack.pop();
  else if (stack[stack.length - 1] !== hash) stack.push(hash);
  if (current && current.cleanup) current.cleanup();
  current = null;
  document.body.classList.remove('chat-view', 'form-view');
  for (const [re, fn] of ROUTES) {
    const m = re.exec(hash);
    if (m) { current = fn(m) || null; break; }
  }
  if (!current) { location.replace('#/'); return; }
  renderNav();
  window.scrollTo(0, 0);
}
window.addEventListener('hashchange', route);

function refresh() {
  renderNav();
  if (current && current.refresh) current.refresh();
}
function statusBlock() {
  if (S.problem) return `<div class="empty">${esc(S.problem)}</div>`;
  if (!S.itemsLoaded) return '<div class="empty">불러오는 중…</div>';
  return '';
}

// ---------- 물건 행 ----------
function line(label, value) {
  return value ? `<div class="ln"><b>${esc(label)}</b>${esc(value)}</div>` : '';
}
function itemRow(r) {
  return `<a class="item ${r.status === 'resolved' ? 'done' : ''}" href="#/item/${safeId(r.id)}">
    ${thumbHtml(r.id + r.updatedAt, r.thumb)}
    <div style="flex:1;min-width:0">
      <div class="top"><span><span class="st">${statusLabel(r)}</span>${r.category ? ' · ' + esc(r.category) : ''}</span><span>${esc(briefDate(r.date))}</span></div>
      <div class="title">${esc(r.name)}</div>
      ${line(placeTitle(r), r.place)}${isLost(r) ? line('특징', (r.detail || '').split('\n')[0]) : line('맡긴 곳', r.storage)}
    </div></a>`;
}
function chatRow(c) {
  let last = c.lastText || '대화를 시작해 보세요.';
  if (c.blockedBy) last = '차단된 대화';
  else if (c.leftBy.includes(otherUid(c))) last = '상대가 대화방을 나갔어요.';
  const unread = isUnread(c);
  return `<a class="chatrow" href="#/chat/${safeId(c.id)}">${thumbHtml('chat' + c.itemId, c.itemThumb)}
    <div style="flex:1;min-width:0"><div class="l1"><span class="who"><span class="n">${esc(otherName(c))}</span><span class="it">${esc(c.itemName)}</span></span><span class="tm">${c.lastText ? timeLabel(c.lastAt) : ''}</span></div>
    <div class="l2"><span class="last ${unread ? 'unread' : ''}">${esc(last)}</span>${unread ? '<i class="dot"></i>' : ''}</div></div></a>`;
}

// ---------- 홈 ----------
function menuCard(href, ic, color, title, sub) {
  return `<a class="menu" href="${href}" data-nav><svg class="mi" viewBox="0 0 24 24" aria-hidden="true" style="fill:${color}"><path d="${P[ic]}"/></svg>
    <div style="flex:1"><b>${title}</b><small>${esc(sub)}</small></div>${icon('chev', 'chev')}</a>`;
}
function homeView() {
  setBar({ title: '창의경영고 분실물 센터' });
  const render = () => {
    const open = (k) => S.items.filter((r) => r.kind === k && r.status === 'open').length;
    const loaded = S.itemsLoaded;
    const recent = statusBlock() || (S.items.length ? S.items.slice(0, 3).map(itemRow).join('') : '<div class="empty">아직 등록된 물건이 없어요.</div>');
    view.innerHTML = `<div class="page">
      <section class="hero"><h2>교실, 복도, 급식실…<br>잃어버린 물건이 있나요?</h2>
        <p>학교에 보관 중인 습득물을 찾아보거나,<br>잃어버린 물건을 신고해 보세요.</p>${WALLET}</section>
      <div class="menus">
        ${menuCard('#/found', 'box', 'var(--amber)', '보관 중이에요', loaded ? `주인을 기다리는 습득물 ${open('found')}건` : '주인을 기다리는 습득물')}
        ${menuCard('#/lost', 'search', 'var(--green)', '찾아 주세요', loaded ? `친구가 찾고 있는 분실물 ${open('lost')}건` : '친구가 찾고 있는 분실물')}
        ${menuCard('#/new/lost', 'megaphone', 'var(--red)', '분실물 신고', '잃어버린 물건을 신고해요.')}
        ${menuCard('#/new/found', 'addbox', 'var(--blue)', '습득물 등록', '주운 물건을 사진과 함께 등록해요.')}
        <p class="caption">올린 물건은 우리 학교 학생 누구나 볼 수 있어요. 주인이나 주운 사람과는 앱 안에서 바로 채팅할 수 있어요.</p>
      </div>
      <div class="home-recent"><div class="section-h">최근 등록</div><div class="list" style="border-top:1px solid var(--line);border-bottom:1px solid var(--line)">${recent}</div></div>
    </div>`;
  };
  render();
  return { refresh: render };
}

// ---------- 목록 ----------
function listView(kind) {
  const st = listState[kind];
  const lost = kind === 'lost';
  setBar({
    title: lost ? '물건을 찾고 있어요' : '주인을 찾아요',
    right: `<button class="icon-btn" id="btn-search" aria-label="검색">${icon('search')}</button><a class="text-btn" href="#/new/${kind}" data-nav style="text-decoration:none">${lost ? '신고' : '등록'}</a>`,
  });
  view.innerHTML = `<div class="page">
    <div class="searchbox" ${st.search ? '' : 'hidden'}><input class="input" id="q" type="search" maxlength="40" placeholder="물건명, 장소, 특징 검색" value="${esc(st.q)}"></div>
    <div class="chips" id="chips">${['', ...CATEGORIES].map((c) => `<button class="chip" data-c="${esc(c)}">${c || '전체'}</button>`).join('')}</div>
    <div class="filterbar"><span class="count" id="count"></span>
      <label>${lost ? '찾은 물건도 보기' : '돌려준 물건도 보기'} <input type="checkbox" class="switch" id="resolved" ${st.resolved ? 'checked' : ''}></label></div>
    <div id="rows"></div></div>`;
  $('#btn-search').onclick = () => {
    st.search = !st.search;
    $('.searchbox').hidden = !st.search;
    if (st.search) $('#q').focus(); else { st.q = ''; $('#q').value = ''; render(); }
  };
  $('#q').oninput = (e) => { st.q = e.target.value; render(); };
  $('#chips').onclick = (e) => { const b = e.target.closest('.chip'); if (b) { st.cat = b.dataset.c; render(); } };
  $('#resolved').onchange = (e) => { st.resolved = e.target.checked; render(); };
  const render = () => {
    document.querySelectorAll('#chips .chip').forEach((b) => b.classList.toggle('on', b.dataset.c === st.cat));
    const q = st.q.trim().toLowerCase();
    const all = S.items.filter((r) => r.kind === kind);
    const shown = all.filter((r) => (st.resolved || r.status === 'open') && (!st.cat || r.category === st.cat)
      && (!q || [r.name, r.place, r.detail, r.category, r.storage].some((s) => s.toLowerCase().includes(q))));
    $('#count').textContent = `${st.resolved ? '전체' : lost ? '찾는 중' : '보관 중'} ${shown.length}건`;
    let empty = '';
    if (S.problem) empty = S.problem;
    else if (!S.itemsLoaded) empty = '불러오는 중…';
    else if (!all.length) empty = lost ? "아직 등록된 분실물이 없어요.\n오른쪽 위 '신고'로 잃어버린 물건을 알려 주세요." : "아직 등록된 습득물이 없어요.\n물건을 주웠다면 오른쪽 위 '등록'을 눌러 주세요.";
    else if (q) empty = `'${st.q.trim()}'에 맞는 물건이 없어요.`;
    else empty = '조건에 맞는 물건이 없어요.';
    $('#rows').innerHTML = shown.length ? `<div class="list">${shown.map(itemRow).join('')}</div>` : `<div class="empty-big">${esc(empty)}</div>`;
  };
  render();
  return { refresh: render };
}

// ---------- 상세 ----------
function itemView(id) {
  let photo = null, photoFor = '', loadingSingle = false, single = null;
  setBar({ title: '', back: true });
  const render = () => {
    const r = findItem(id) || single;
    if (!r) {
      if (S.uid && !loadingSingle) {
        loadingSingle = true;
        getDoc(doc(db, 'items', id)).then((d) => {
          if (d.exists()) { single = itemFrom(d); render(); } else view.innerHTML = '<div class="empty-big">삭제된 글이에요.</div>';
        }).catch(() => { view.innerHTML = '<div class="empty-big">불러오지 못했어요.</div>'; });
      }
      if (!single) view.innerHTML = '<div class="empty-big">불러오는 중…</div>';
      return;
    }
    const mine = r.ownerUid === S.uid;
    setBar({ title: kindLabel(r.kind), back: true, right: mine ? `<a class="text-btn" href="#/edit/${safeId(r.id)}" style="text-decoration:none">수정</a>` : '' });
    const field = (k, v) => `<div class="field"><dt>${esc(k)}</dt><dd class="${v ? '' : 'none'}">${v ? esc(v) : '적지 않음'}</dd></div>`;
    const fields = [field('종류', r.category), field(placeTitle(r), r.place), field(dateTitle(r), fullDate(r.date)),
      ...(isLost(r) ? [] : [field('맡긴 곳', r.storage)]), field('특징', r.detail), field('올린 사람', r.ownerName)];
    const chats = S.chats.filter((c) => c.itemId === r.id);
    const m = r.status === 'resolved' ? [] : matches(r);
    const other = isLost(r) ? '습득물' : '분실물';
    const primary = mine ? (r.status === 'resolved' ? (isLost(r) ? '다시 찾는 중으로' : '다시 보관 중으로') : (isLost(r) ? '찾았어요' : '주인에게 돌려줬어요'))
      : (isLost(r) ? '제가 주웠어요 · 채팅' : '제 물건이에요 · 채팅');
    const note = mine ? "내가 올린 글이에요. 채팅이 오면 아래 '이 물건으로 온 대화'와 채팅 탭에 보여요."
      : isLost(r) ? '이 물건을 주웠다면 채팅으로 주인에게 알려 주세요. 로그인하지 않아도 돼요.'
        : '내 물건이라면 채팅으로 주운 사람과 돌려받을 장소와 시간을 정해 보세요. 로그인하지 않아도 돼요.';
    const thumbUrl = photoUrl(r.id + r.updatedAt, r.thumb);
    view.innerHTML = `<div class="page">
      ${r.hasPhoto ? `<img class="photo-big" id="photo" alt="${esc(r.name)} 사진" src="${photo ? photoUrl('full' + r.id + r.updatedAt, photo) : thumbUrl}">` : ''}
      <div class="head"><div class="caption">${kindLabel(r.kind)} · ${briefMs(r.createdAt)} 올림 · ${esc(r.ownerName)}</div>
        <h2>${esc(r.name)}</h2>
        <div class="status ${r.status === 'resolved' ? 'done' : ''}">${statusLabel(r)}${r.status === 'resolved' && r.resolvedAt ? ' · ' + briefMs(r.resolvedAt) : ''}</div>
        <div class="btn-row"><button class="btn primary" id="primary">${primary}</button><button class="btn secondary" id="share">공유하기</button></div>
        <div class="caption">${note}</div></div>
      <div class="section-h">내용</div><dl class="section" style="margin:0">${fields.join('<div class="divider"></div>')}</dl>
      ${mine ? `<div class="section-h">이 물건으로 온 대화</div><div class="section list">${chats.length ? chats.map(chatRow).join('') : '<div class="empty">아직 온 대화가 없어요.</div>'}</div>` : ''}
      ${r.status === 'resolved' ? '' : `<div class="section-h">비슷한 ${other}</div><div class="section list">${m.length ? m.map(itemRow).join('') : `<div class="empty">아직 비슷한 ${other}이 없어요. 종류와 이름이 비슷한 물건이 올라오면 여기에 보여요.</div>`}</div>`}
      <div class="section danger-row"><button id="bottom">${mine ? '삭제하기' : '이 글 신고하기'}</button></div></div>`;
    const ph = $('#photo');
    if (ph) ph.onclick = () => showPhoto(photo ? photoUrl('full' + r.id + r.updatedAt, photo) : thumbUrl);
    if (r.hasPhoto && photoFor !== r.id + r.updatedAt) {
      photoFor = r.id + r.updatedAt;
      getDoc(doc(db, 'items', r.id, 'photo', 'main')).then((d) => {
        const data = d.exists() ? d.data().data : '';
        if (isB64(data)) { photo = data; const el = $('#photo'); if (el) el.src = photoUrl('full' + r.id + r.updatedAt, data); }
      }).catch(() => {});
    }
    $('#share').onclick = () => share(r, photo);
    $('#primary').onclick = async () => {
      if (mine) { setResolved(r, r.status !== 'resolved'); toast(r.status === 'resolved' ? '다시 진행 중으로 바꿨어요.' : '해결로 바꿨어요.'); return; }
      try { location.hash = '#/chat/' + await openChat(r); } catch { toast('인터넷 연결을 확인해 주세요.'); }
    };
    $('#bottom').onclick = async () => {
      if (mine) {
        const k = await dialog({ title: '삭제할까요?', text: `'${r.name}' 글과 사진을 지웁니다. 이 물건으로 나눈 대화는 남아요.`, actions: [['cancel', '취소', 'muted'], ['del', '삭제', 'danger']] });
        if (k === 'del') { deleteItem(r); toast('삭제했어요.'); location.replace('#/'); }
      } else {
        const reason = await askReason();
        if (reason) { report(r.ownerUid, r.id, '', reason); toast('신고했어요. 운영자가 확인할게요.'); }
      }
    };
  };
  render();
  return { refresh: render };
}

async function askReason() {
  let picked = null;
  const body = `<div class="opts">${REASONS.map((r, i) => `<label class="opt"><input type="radio" name="reason" value="${i}">${esc(r)}</label>`).join('')}</div>`;
  const k = await dialog({
    title: '신고하기', body, actions: [['cancel', '취소', 'muted'], ['ok', '신고', 'danger']],
    onOpen: {
      validate: (bg) => { const c = bg.querySelector('input[name=reason]:checked'); if (!c) { toast('이유를 골라 주세요.'); return false; } picked = REASONS[+c.value]; return true; },
    },
  });
  return k === 'ok' ? picked : null;
}

// ---------- 등록, 수정 ----------
function formView(kindArg, editId) {
  const editing = editId ? findItem(editId) : null;
  if (editId && (!editing || editing.ownerUid !== S.uid)) {
    setBar({ title: '수정', back: true });
    view.innerHTML = `<div class="empty-big">${S.itemsLoaded ? '이 글을 고칠 수 없어요.' : '불러오는 중…'}</div>`;
    return { refresh: () => { if (S.itemsLoaded && findItem(editId)) route(); } };
  }
  document.body.classList.add('form-view');
  const kind = editing ? editing.kind : kindArg;
  const lost = kind === 'lost';
  setBar({ title: editing ? `${kindLabel(kind)} 수정` : lost ? '분실물 신고' : '습득물 등록', back: () => leave() });
  let photoState = editing && editing.hasPhoto ? 'keep' : 'none';
  let newPhoto = null; // { full, thumb }
  let busy = false;
  view.innerHTML = `<div class="page">
    <p class="caption" style="padding:14px 16px;margin:0">${lost ? '물건의 생김새와 잃어버린 곳을 자세히 적을수록 찾기 쉬워요. 비슷한 사진이 있으면 같이 올려 주세요.' : '주운 물건은 교무실이나 담임 선생님께 맡기고, 맡긴 곳을 함께 적어 주세요.'}</p>
    <form class="form" id="f" novalidate>
      <label class="l">사진</label>
      <div class="photo-pick"><button type="button" class="photo-box" id="pbox">${icon('camera')}<span id="plabel">사진 추가</span></button>
        <div class="side"><p class="caption" style="margin:0">얼굴이나 이름표가 찍히지 않게 물건만 찍어 주세요.</p><button type="button" class="remove" id="premove" hidden>사진 빼기</button></div></div>
      <label class="l" for="name">물건명</label><input class="input" id="name" maxlength="40" placeholder="예: 검은색 필통" autocomplete="off"><div class="error" id="e-name" hidden></div>
      <label class="l" for="cat">종류</label><select class="input" id="cat"><option value="">선택해 주세요</option>${CATEGORIES.map((c) => `<option>${esc(c)}</option>`).join('')}</select><div class="error" id="e-cat" hidden></div>
      <label class="l" for="place">${lost ? '잃어버린 장소' : '주운 장소'}</label><input class="input" id="place" maxlength="40" placeholder="예: 3층 1학년4반 복도" autocomplete="off">
      <label class="l" for="date">${lost ? '잃어버린 날짜' : '주운 날짜'}</label><input class="input" id="date" type="date" max="${todayIso()}">
      ${lost ? '' : `<label class="l" for="storage">지금 맡겨 둔 곳</label><input class="input" id="storage" maxlength="30" placeholder="예: 교무실" list="storages" autocomplete="off"><datalist id="storages">${STORAGES.map((s) => `<option value="${esc(s)}">`).join('')}</datalist><div class="error" id="e-storage" hidden></div>`}
      <label class="l" for="detail">특징</label><textarea class="input" id="detail" maxlength="300" placeholder="색상, 브랜드, 붙어 있는 스티커 등 공개해도 되는 정보"></textarea>
      <p class="caption" style="margin:8px 0 0">이름, 연락처, 학번 같은 개인정보는 적지 마세요.</p>
    </form></div>
    <div class="bottom-bar"><button class="btn primary" id="submit">${editing ? '저장하기' : lost ? '신고하기' : '등록하기'}</button></div>`;
  const f = (id) => $('#' + id);
  if (editing) {
    f('name').value = editing.name; f('cat').value = editing.category; f('place').value = editing.place;
    f('date').value = parseIso(editing.date) ? editing.date : ''; f('detail').value = editing.detail;
    if (!lost) f('storage').value = editing.storage;
  } else f('date').value = todayIso();
  const snapshot = () => [f('name').value, f('cat').value, f('place').value, f('date').value, lost ? '' : f('storage').value, f('detail').value, photoState, newPhoto ? newPhoto.thumb.length : 0].join('\u0001');
  const initial = snapshot();
  let saved = false;
  const dirty = () => !saved && snapshot() !== initial;
  const renderPhoto = () => {
    const box = f('pbox');
    let url = '';
    if (photoState === 'new' && newPhoto) url = photoUrl('new' + newPhoto.thumb.length + newPhoto.thumb.slice(-16), newPhoto.thumb);
    else if (photoState === 'keep' && editing) url = photoUrl(editing.id + editing.updatedAt, editing.thumb);
    box.style.backgroundImage = url ? `url('${url}')` : '';
    box.classList.toggle('has', !!url);
    f('plabel').textContent = busy ? '불러오는 중…' : '사진 추가';
    f('premove').hidden = photoState === 'none';
    f('submit').disabled = busy;
  };
  renderPhoto();
  f('pbox').onclick = async () => {
    if (busy) return;
    const file = await pickFile();
    if (!file) return;
    busy = true; renderPhoto();
    try {
      const p = await prepareImage(file, MAX_PHOTO);
      if (!p.full || !p.thumb) throw new Error('too big');
      newPhoto = p; photoState = 'new';
    } catch { toast('사진을 불러오지 못했어요. 다른 사진을 골라 주세요.'); }
    busy = false; renderPhoto();
  };
  f('premove').onclick = () => { photoState = 'none'; newPhoto = null; renderPhoto(); };
  const err = (id, msg) => { const e = f('e-' + id); if (e) { e.textContent = msg; e.hidden = !msg; } };
  async function leave() {
    if (dirty()) {
      const k = await dialog({ text: editing ? '고친 내용을 저장하지 않고 나갈까요?' : '작성 중인 내용을 지우고 나갈까요?', actions: [['cancel', '계속 작성', 'muted'], ['go', '나가기', 'danger']] });
      if (k !== 'go') return;
    }
    saved = true;
    goBack();
  }
  f('submit').onclick = () => {
    if (busy) return;
    const name = f('name').value.trim();
    const cat = f('cat').value;
    const storage = lost ? '' : f('storage').value.trim();
    err('name', name ? '' : '물건명을 적어 주세요.');
    err('cat', cat ? '' : '종류를 골라 주세요.');
    if (!lost) err('storage', storage ? '' : '물건을 맡겨 둔 곳을 적어 주세요.');
    if (!name) return f('name').focus();
    if (!cat) return f('cat').focus();
    if (!lost && !storage) return f('storage').focus();
    if (!S.uid) return toast('서버에 연결하는 중이에요. 잠시 뒤 다시 눌러 주세요.');
    const isNew = !editing;
    const r = isNew ? { id: doc(collection(db, 'items')).id, kind, ownerName: nickname(), status: 'open', resolvedAt: 0, thumb: '', hasPhoto: false } : { ...editing };
    r.name = name; r.category = cat; r.place = f('place').value.trim();
    r.date = f('date').value || (editing && !parseIso(editing.date) ? editing.date : '');
    r.storage = storage; r.detail = f('detail').value.trim();
    let photoArg = null;
    if (photoState === 'new' && newPhoto) { r.thumb = newPhoto.thumb; r.hasPhoto = true; photoArg = newPhoto.full; }
    else if (photoState === 'none') { if (r.hasPhoto) photoArg = ''; r.thumb = ''; r.hasPhoto = false; }
    saveItem(r, isNew, photoArg);
    saved = true;
    toast(isNew ? '올렸어요. 이제 다른 학생도 볼 수 있어요.' : '저장했어요.');
    if (isNew) location.replace('#/item/' + r.id); else goBack();
  };
  return { dirty };
}

// ---------- 채팅 목록 ----------
function chatsView() {
  setBar({ title: '채팅' });
  const render = () => {
    view.innerHTML = `<div class="page">${S.chats.length ? `<div class="list">${S.chats.map(chatRow).join('')}</div>`
      : '<div class="empty-big">아직 대화가 없어요.\n습득물이나 분실물 상세 화면에서\n채팅하기를 눌러 대화를 시작해 보세요.</div>'}</div>`;
  };
  render();
  return { refresh: render };
}

// ---------- 채팅방 ----------
function chatView(id) {
  document.body.classList.add('chat-view');
  let chat = null, messages = [], markedAt = 0, drawerOpen = false;
  const chatRef = doc(db, 'chats', id);
  setBar({ title: '', back: true, right: `<button class="icon-btn" id="btn-menu" aria-label="채팅방 메뉴">${icon('menu')}</button>` });
  view.innerHTML = `<a class="itembar" id="itembar" href="#"></a><div class="msgs" id="msgs"></div>
    <div class="inputbar" id="inputbar"><button class="icon-btn" id="btn-photo" aria-label="사진 보내기" style="color:var(--text3)">${icon('camera')}</button>
      <textarea id="input" rows="1" maxlength="1000" placeholder="메시지 보내기" aria-label="메시지"></textarea><button class="btn dark" id="btn-send">전송</button></div>
    <div class="closed" id="closed" hidden></div>
    <div class="scrim" id="scrim" hidden></div><aside class="drawer" id="drawer" aria-label="채팅방 메뉴" hidden></aside>`;
  const msgs = $('#msgs'), input = $('#input');

  const unsubChat = onSnapshot(chatRef, (d) => {
    if (!d.exists()) { view.innerHTML = '<div class="empty-big">대화방을 찾을 수 없어요.</div>'; return; }
    chat = chatFrom(d);
    render();
    markRead();
  }, () => { view.innerHTML = '<div class="empty-big">이 대화방을 볼 수 없어요.</div>'; });
  const unsubMsgs = onSnapshot(query(collection(chatRef, 'messages'), orderBy('at', 'asc'), limitToLast(300)), (snap) => {
    messages = snap.docs.map((d) => {
      const x = d.data({ serverTimestamps: 'estimate' });
      return { id: d.id, sender: x.sender || '', type: x.type || 'text', text: x.text || '', image: x.image || '', at: ms(x.at), pending: d.metadata.hasPendingWrites };
    });
    renderMessages();
    if (drawerOpen) renderDrawer();
    markRead();
  });

  function markRead() {
    if (!chat || !isUnread(chat) || chat.lastAt === markedAt || document.hidden) return;
    markedAt = chat.lastAt;
    updateDoc(chatRef, { [myReadField(chat)]: serverTimestamp() }).catch(() => {});
  }
  const onVisible = () => markRead();
  document.addEventListener('visibilitychange', onVisible);

  function closedReason() {
    if (!chat) return null;
    if (chat.blockedBy === S.uid) return '내가 차단한 대화예요. 메뉴에서 차단을 풀 수 있어요.';
    if (chat.blockedBy) return '상대가 대화를 차단했어요.';
    if (chat.leftBy.includes(otherUid(chat))) return '상대가 대화방을 나갔어요.';
    return null;
  }

  function render() {
    if (!chat) return;
    const item = findItem(chat.itemId);
    setBar({ title: `${chat.itemName} · ${otherName(chat)}`, back: true, right: `<button class="icon-btn" id="btn-menu" aria-label="채팅방 메뉴">${icon('menu')}</button>` });
    $('#btn-menu').onclick = openDrawer;
    const sub = `${kindLabel(chat.itemKind)}${item ? ' · ' + statusLabel(item) : ''} · 나는 ${myRole(chat)}`;
    const bar = $('#itembar');
    bar.href = '#/item/' + safeId(chat.itemId);
    bar.innerHTML = `${thumbHtml(item ? item.id + item.updatedAt : 'chat' + chat.itemId, item ? item.thumb : chat.itemThumb)}<div style="flex:1;min-width:0"><b>${esc(chat.itemName)}</b><small>${esc(sub)}</small></div>${icon('chev', 'chev')}`;
    const closed = closedReason();
    $('#inputbar').hidden = !!closed;
    $('#closed').hidden = !closed;
    if (closed) $('#closed').textContent = closed;
    if (drawerOpen) renderDrawer();
    renderMessages();
  }

  function renderMessages() {
    const nearBottom = msgs.scrollHeight - msgs.scrollTop - msgs.clientHeight < 80;
    let html = '';
    messages.forEach((m, i) => {
      const prev = messages[i - 1], next = messages[i + 1];
      const day = isoOf(new Date(m.at));
      const newDay = !prev || isoOf(new Date(prev.at)) !== day;
      if (newDay) html += `<div class="day"><span>${fullDate(day)}</span></div>`;
      if (m.type === 'notice') { html += `<div class="notice">${esc(m.text)}</div>`; return; }
      const mine = m.sender === S.uid;
      const first = newDay || !prev || prev.sender !== m.sender || prev.type === 'notice';
      const last = !next || next.sender !== m.sender || next.type === 'notice' || Math.floor(next.at / 60000) !== Math.floor(m.at / 60000);
      const time = last ? `<span class="tm">${m.pending ? '보내는 중' : clock(m.at)}</span>` : '';
      let body;
      if (m.type === 'image') {
        const url = photoUrl('m' + m.id, m.image);
        body = url ? `<img src="${url}" alt="보낸 사진" data-photo="${url}">` : '';
      } else if (m.type === 'meet') {
        const [where, when] = m.text.split('\n');
        body = `<div class="bubble"><span class="meet-label">약속</span>장소  ${esc(where)}\n시간  ${esc(when || '')}</div>`;
      } else body = `<div class="bubble">${esc(m.text)}</div>`;
      if (!mine && first && chat) html += `<div class="who">${esc(otherName(chat))}</div>`;
      html += `<div class="msg ${mine ? 'me' : ''}">${mine ? time + body : body + time}</div>`;
    });
    msgs.innerHTML = html || '<div class="notice" style="padding-top:40px">첫 메시지를 보내 보세요. 만날 장소와 시간은 메뉴의 \'약속 잡기\'로 정할 수 있어요.</div>';
    if (nearBottom || messages.length && messages[messages.length - 1].sender === S.uid) msgs.scrollTop = msgs.scrollHeight;
  }
  msgs.addEventListener('click', (e) => { const img = e.target.closest('img[data-photo]'); if (img) showPhoto(img.dataset.photo); });

  function sendText() {
    const text = input.value.trim();
    if (!text || !chat || closedReason()) return;
    send(chat, 'text', text, '');
    input.value = '';
    input.style.height = '';
    input.focus();
  }
  $('#btn-send').onclick = sendText;
  input.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing && !matchMedia('(pointer: coarse)').matches) { e.preventDefault(); sendText(); }
  });
  input.addEventListener('input', () => { input.style.height = ''; input.style.height = Math.min(120, input.scrollHeight) + 'px'; });
  $('#btn-photo').onclick = async () => {
    if (!chat || closedReason()) return;
    const file = await pickFile();
    if (!file) return;
    toast('사진을 보내는 중이에요.');
    try {
      const p = await prepareImage(file, MAX_CHAT_PHOTO);
      if (!p.full) throw new Error();
      send(chat, 'image', '', p.full);
    } catch { toast('사진을 보내지 못했어요.'); }
  };

  // 메뉴 서랍
  function openDrawer() {
    if (!chat) return;
    drawerOpen = true;
    renderDrawer();
    const s = $('#scrim'), d = $('#drawer');
    s.hidden = false; d.hidden = false;
    requestAnimationFrame(() => { s.classList.add('show'); d.classList.add('show'); });
  }
  function closeDrawer() {
    if (!drawerOpen) return;
    drawerOpen = false;
    const s = $('#scrim'), d = $('#drawer');
    s.classList.remove('show'); d.classList.remove('show');
    setTimeout(() => { if (!drawerOpen) { s.hidden = true; d.hidden = true; } }, 230);
  }
  $('#scrim').onclick = closeDrawer;
  const photos = () => messages.filter((m) => m.type === 'image' && isB64(m.image));
  function renderDrawer() {
    const item = findItem(chat.itemId);
    const owner = item && item.ownerUid === S.uid;
    const closed = closedReason();
    const ps = photos();
    const recent = ps.slice(-6).reverse();
    const blockedByOther = chat.blockedBy && chat.blockedBy !== S.uid;
    const sub = `${kindLabel(chat.itemKind)}${item ? ' · ' + statusLabel(item) : ''} · 나는 ${myRole(chat)}`;
    $('#drawer').innerHTML = `<h3>채팅방 메뉴</h3>
      <a class="ditem" href="#/item/${safeId(chat.itemId)}">${thumbHtml(item ? item.id + item.updatedAt : 'chat' + chat.itemId, item ? item.thumb : chat.itemThumb)}<div style="flex:1;min-width:0"><b>${esc(chat.itemName)}</b><small>${esc(sub)}</small></div>${icon('chev', 'chev')}</a>
      <div class="ph-h"><span>사진 ${ps.length}</span>${ps.length > 6 ? '<button class="text-btn" data-a="all">모두 보기</button>' : ''}</div>
      ${recent.length ? `<div class="grid">${recent.map((m) => { const u = photoUrl('m' + m.id, m.image); return `<img src="${u}" alt="" data-photo="${u}">`; }).join('')}</div>` : '<p class="caption" style="padding:6px 20px 14px;margin:0">주고받은 사진이 여기에 모여요.</p>'}
      <div class="sep"></div>
      ${closed ? '' : '<button class="act" data-a="meet">약속 잡기</button>'}
      ${owner ? `<button class="act" data-a="resolve">${item.status === 'resolved' ? (isLost(item) ? '다시 찾는 중으로 바꾸기' : '다시 보관 중으로 바꾸기') : (isLost(item) ? '물건을 찾았어요' : '주인에게 돌려줬어요')}</button>` : ''}
      <button class="act" data-a="item">물건 정보 보기</button>
      <div class="sep"></div>
      <button class="act" data-a="report">신고하기</button>
      ${blockedByOther ? '' : `<button class="act" data-a="block">${chat.blockedBy === S.uid ? '차단 풀기' : '차단하기'}</button>`}
      <button class="act red" data-a="leave">채팅방 나가기</button>`;
  }
  $('#drawer').addEventListener('click', async (e) => {
    const img = e.target.closest('img[data-photo]');
    if (img) return showPhoto(img.dataset.photo);
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (!a) return;
    const item = findItem(chat.itemId);
    if (a === 'all') return gallery();
    closeDrawer();
    if (a === 'item') location.hash = '#/item/' + safeId(chat.itemId);
    else if (a === 'meet') meet();
    else if (a === 'resolve' && item) {
      if (item.status === 'resolved') return setResolved(item, false);
      const k = await dialog({ text: `${isLost(item) ? '물건을 찾았다고' : '주인에게 물건을 돌려줬다고'} 표시할까요? 목록에서 '${isLost(item) ? '찾음' : '돌려줌'}'으로 바뀌어요.`, actions: [['cancel', '취소', 'muted'], ['ok', '표시하기']] });
      if (k === 'ok') { setResolved(item, true); send(chat, 'notice', isLost(item) ? '주인이 물건을 찾았다고 표시했어요.' : '주운 사람이 물건을 돌려줬다고 표시했어요.', ''); }
    } else if (a === 'report') {
      const reason = await askReason();
      if (!reason) return;
      report(otherUid(chat), chat.itemId, chat.id, reason);
      if (chat.blockedBy) return toast('신고했어요. 운영자가 확인할게요.');
      const k = await dialog({ title: '신고했어요', text: '운영자가 확인할게요. 이 사람과 더 대화하지 않으려면 차단할 수 있어요.', actions: [['cancel', '닫기', 'muted'], ['block', '차단하기', 'danger']] });
      if (k === 'block') updateDoc(chatRef, { blockedBy: S.uid }).catch(fail('바꾸지 못했어요.'));
    } else if (a === 'block') {
      if (chat.blockedBy === S.uid) { updateDoc(chatRef, { blockedBy: '' }).catch(fail('바꾸지 못했어요.')); return toast('차단을 풀었어요.'); }
      const k = await dialog({ title: '차단할까요?', text: '차단하면 이 대화에서 서로 메시지를 보낼 수 없어요. 메뉴에서 언제든 풀 수 있어요.', actions: [['cancel', '취소', 'muted'], ['ok', '차단', 'danger']] });
      if (k === 'ok') updateDoc(chatRef, { blockedBy: S.uid }).catch(fail('바꾸지 못했어요.'));
    } else if (a === 'leave') {
      const k = await dialog({ title: '채팅방을 나갈까요?', text: '대화 목록에서 사라지고, 상대도 더 이상 메시지를 보낼 수 없어요.', actions: [['cancel', '취소', 'muted'], ['ok', '나가기', 'danger']] });
      if (k === 'ok') { updateDoc(chatRef, { leftBy: arrayUnion(S.uid) }).catch(fail('나가지 못했어요.')); location.replace('#/chats'); }
    }
  });

  function gallery() {
    const ps = photos().slice().reverse();
    const v = document.createElement('div');
    v.className = 'dialog-bg';
    v.style.placeItems = 'stretch';
    v.style.padding = '0';
    v.innerHTML = `<div style="background:var(--surface);display:flex;flex-direction:column;height:100%"><header class="appbar" style="position:relative"><div class="left"><button class="icon-btn" aria-label="닫기" data-close>${icon('back')}</button></div><h1>사진 ${ps.length}장</h1></header>
      <div class="grid" style="overflow-y:auto;padding:4px">${ps.map((m) => { const u = photoUrl('m' + m.id, m.image); return `<img src="${u}" alt="" data-photo="${u}">`; }).join('')}</div></div>`;
    v.addEventListener('click', (e) => {
      if (e.target.closest('[data-close]')) return v.remove();
      const img = e.target.closest('img[data-photo]');
      if (img) showPhoto(img.dataset.photo);
    });
    document.body.appendChild(v);
  }

  async function meet() {
    const now = new Date();
    now.setMinutes(now.getMinutes() + 30 - (now.getMinutes() % 30), 0, 0);
    const body = `<label class="l" for="m-place">만날 장소</label><input class="input" id="m-place" maxlength="40" placeholder="예: 1층 교무실 앞">
      <label class="l" for="m-date">날짜</label><input class="input" id="m-date" type="date" min="${todayIso()}" value="${isoOf(now)}">
      <label class="l" for="m-time">시간</label><input class="input" id="m-time" type="time" value="${pad(now.getHours())}:${pad(now.getMinutes())}">`;
    let values = null;
    const k = await dialog({
      title: '약속 잡기', body, actions: [['cancel', '취소', 'muted'], ['ok', '보내기']],
      onOpen: {
        validate: (bg) => {
          const place = bg.querySelector('#m-place').value.trim();
          const date = bg.querySelector('#m-date').value, time = bg.querySelector('#m-time').value;
          if (!place) { toast('만날 장소를 적어 주세요.'); return false; }
          if (!date || !time) { toast('날짜와 시간을 골라 주세요.'); return false; }
          const [h, mi] = time.split(':').map(Number);
          const d = parseIso(date); d.setHours(h, mi, 0, 0);
          values = `${place}\n${fullDate(date)} ${clock(d.getTime())}`;
          return true;
        },
      },
    });
    if (k === 'ok' && values && chat && !closedReason()) send(chat, 'meet', values, '');
  }

  return {
    refresh: () => { if (chat) render(); },
    cleanup: () => { unsubChat(); unsubMsgs(); document.removeEventListener('visibilitychange', onVisible); },
  };
}

// ---------- 이용 방법 ----------
const GUIDE = [
  ['물건을 잃어버렸다면', true, [
    "'습득물' 탭에서 누가 이미 주워서 올려 두었는지 먼저 찾아보세요. 위쪽 종류 버튼이나 검색으로 좁힐 수 있어요.",
    "없으면 홈의 '분실물 신고'를 눌러 물건 이름, 종류, 잃어버린 장소와 날짜를 적어 올려요. 비슷한 사진이 있으면 같이 올리면 좋아요.",
    "내가 올린 글 아래 '비슷한 습득물'을 가끔 확인해 보세요. 비슷한 물건이 올라오면 거기에 보여요.",
    "내 물건 같으면 '제 물건이에요 · 채팅'을 눌러 주운 사람과 이야기하고, 채팅방 메뉴의 '약속 잡기'로 만날 장소와 시간을 정해요.",
    "돌려받았으면 내 글에서 '찾았어요'를 눌러 주세요. 다른 친구들이 헷갈리지 않아요."]],
  ['물건을 주웠다면', true, [
    '지갑, 휴대폰 같은 귀중품은 먼저 담임 선생님이나 교무실에 맡겨요.',
    "홈의 '습득물 등록'에서 물건 사진을 찍고, 주운 장소와 맡겨 둔 곳을 적어 올려요.",
    "주인이 채팅을 보내면 '채팅' 탭에 빨간 점이 생겨요. 돌려줄 장소와 시간을 정해요.",
    "돌려줬으면 글이나 채팅방 메뉴에서 '주인에게 돌려줬어요'를 눌러 주세요."]],
  ['채팅할 때 지켜 주세요', false, [
    '전화번호, 주소, 학번 같은 개인정보는 보내지 마세요.',
    '만날 때는 교무실 앞처럼 사람이 많은 학교 안 장소에서 만나요.',
    '불쾌한 말을 들었다면 채팅방 오른쪽 위 메뉴에서 신고하거나 차단할 수 있어요.']],
  ['자주 묻는 질문', false, [
    ['로그인해야 하나요?', '아니요. 처음 열면 익명 계정이 자동으로 만들어져서 바로 쓸 수 있어요. 이름 대신 닉네임이 보여요.'],
    ['닉네임은 어떻게 바꾸나요?', "아래 '내 정보'에서 바꿀 수 있어요. 실명이나 학번은 쓰지 마세요."],
    ['브라우저 기록을 지우면 어떻게 되나요?', '익명 계정과 대화 목록이 사라져요. 올린 글은 남지만 다시 고칠 수는 없어요.']]],
];
function guideHtml() {
  return GUIDE.map(([title, numbered, rows]) => `<div class="section-h" style="color:var(--text2);font-size:14px">${title}</div>
    <div class="section">${rows.map((r, i) => `<div class="step"><span class="no">${numbered ? i + 1 : '·'}</span><p>${Array.isArray(r) ? `<b>${esc(r[0])}</b><br>${esc(r[1])}` : esc(r)}</p></div>`).join('<div class="divider"></div>')}</div>`).join('');
}

// ---------- 내 정보 ----------
function meView() {
  setBar({ title: '이용 방법' });
  const render = () => {
    const mine = S.items.filter((r) => r.ownerUid === S.uid);
    view.innerHTML = `<div class="page">${guideHtml()}
      <div class="section-h">내 정보</div>
      <div class="section"><button class="row" id="nick"><span class="grow">닉네임</span><span style="color:var(--text2)">${esc(nickname())}</span>${icon('chev', 'chev')}</button>
        <p class="caption" style="padding:2px 16px 14px;margin:0">로그인 없이 익명 계정으로 이용하고 있어요. 브라우저의 사이트 데이터를 지우면 이 계정과 대화 목록도 함께 사라져요.</p></div>
      <div class="section-h">내가 올린 물건</div>
      <div class="section list">${statusBlock() || (mine.length ? mine.map(itemRow).join('') : '<div class="empty">아직 올린 물건이 없어요.</div>')}</div>
      <div class="section-h">저장과 개인정보</div>
      <div class="section"><p style="margin:0;padding:13px 16px;color:var(--text2);font-size:14px">올린 물건과 채팅은 분실물 센터 서버(Google Firebase, 서울)에 저장돼요. 물건 글은 앱을 쓰는 사람 누구나 볼 수 있고, 채팅은 대화하는 두 사람만 볼 수 있어요. 불쾌한 글이나 대화는 신고해 주세요.</p></div>
      <div class="section-h">정보</div>
      <div class="section"><a class="row" href="../">앱 설치 안내<span class="grow"></span>${icon('chev', 'chev')}</a><div class="divider"></div>
        <a class="row" href="${HOMEPAGE}" target="_blank" rel="noopener">학교 홈페이지<span class="grow"></span>${icon('chev', 'chev')}</a><div class="divider"></div>
        <div class="row"><span class="grow">버전</span><span style="color:var(--text3)">웹 ${VERSION}</span></div></div>
    </div>`;
    $('#nick').onclick = async () => {
      const body = '<p>채팅과 물건 글에 보이는 이름이에요. 실명이나 학번은 쓰지 마세요. (12자까지)</p><input class="input" id="nick-in" maxlength="12">';
      let value = '';
      const k = await dialog({
        title: '닉네임', body, actions: [['cancel', '취소', 'muted'], ['ok', '저장']],
        onOpen: {
          init: (bg) => { const i = bg.querySelector('#nick-in'); i.value = nickname(); i.select(); },
          validate: (bg) => { value = bg.querySelector('#nick-in').value.trim(); if (!value) { toast('닉네임을 적어 주세요.'); return false; } return true; },
        },
      });
      if (k === 'ok') { store.set('lf_nick', value); toast(`앞으로 올리는 글과 새 대화에 '${value}'(으)로 보여요.`); render(); }
    };
  };
  render();
  return { refresh: render };
}

// ---------- 설치 ----------
let installEvent = null;
window.addEventListener('beforeinstallprompt', (e) => {
  e.preventDefault();
  installEvent = e;
  if (store.get('lf_install_hide')) return;
  $('#banner').innerHTML = '<div class="banner"><span>앱으로 설치하면 바탕화면이나 시작 메뉴에서 바로 열 수 있어요.</span><button class="btn primary" id="install" style="height:36px">설치</button><button class="text-btn" id="install-x" style="color:var(--text3)">닫기</button></div>';
  $('#install').onclick = async () => { installEvent.prompt(); await installEvent.userChoice; $('#banner').innerHTML = ''; };
  $('#install-x').onclick = () => { store.set('lf_install_hide', '1'); $('#banner').innerHTML = ''; };
});
window.addEventListener('appinstalled', () => { $('#banner').innerHTML = ''; toast('설치했어요.'); });
if ('serviceWorker' in navigator) navigator.serviceWorker.register('../sw.js', { scope: '../' }).catch(() => {});

route();
