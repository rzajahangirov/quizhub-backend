// Seeds a local QuizHub demo backend with realistic Azerbaijani sample data through the public API.
// Usage: node scripts/demo-data/seed.mjs   (see README.md in this folder)
// Environment: DEMO_BASE_URL (default http://127.0.0.1:8090), DEMO_DB_CONTAINER, DEMO_BACKEND_CONTAINER,
// DEMO_PASSWORD (default: random), DEMO_OUTPUT (credentials file). Refuses non-local hosts.
import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { writeFileSync } from 'node:fs';
import { deflateSync, crc32 } from 'node:zlib';

const BASE = (process.env.DEMO_BASE_URL ?? 'http://127.0.0.1:8090').replace(/\/$/, '');
const DB = process.env.DEMO_DB_CONTAINER ?? 'quizhub-demo-db-1';
const BACKEND = process.env.DEMO_BACKEND_CONTAINER ?? 'quizhub-demo-backend-1';
const PASSWORD = process.env.DEMO_PASSWORD ?? 'Demo-' + randomBytes(9).toString('base64url');
const OUTPUT = process.env.DEMO_OUTPUT ?? 'demo-accounts.md';
if (!/^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(BASE)) {
  throw new Error('Refusing to seed a non-local backend: ' + BASE);
}

// ---------- HTTP helpers ----------
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

async function waitReady() {
  for (let i = 0; i < 90; i++) {
    try { if ((await fetch(BASE + '/actuator/health/readiness')).ok) return; } catch { /* not up yet */ }
    await sleep(2000);
  }
  throw new Error('Backend did not become ready at ' + BASE);
}

async function api(method, path, { token, body, form } = {}, attempt = 0) {
  const headers = token ? { authorization: 'Bearer ' + token } : {};
  if (body !== undefined) headers['content-type'] = 'application/json';
  const response = await fetch(BASE + '/api/v1' + path, { method, headers, body: form ?? (body === undefined ? undefined : JSON.stringify(body)) });
  if (response.status === 429 && attempt < 4) {
    const wait = Number(response.headers.get('retry-after') ?? '30');
    console.log(`  rate limited on ${path}, waiting ${wait}s`);
    await sleep((wait + 1) * 1000);
    return api(method, path, { token, body, form }, attempt + 1);
  }
  const text = await response.text();
  if (!response.ok) throw new Error(`${method} ${path} -> ${response.status} ${text.slice(0, 300)}`);
  return text ? JSON.parse(text).data : undefined;
}

function sql(statement) {
  return execFileSync('docker', ['exec', '-i', DB, 'psql', '-U', 'quizhub', '-d', 'quizhub', '-v', 'ON_ERROR_STOP=1', '-At'],
    { input: statement, encoding: 'utf8' }).trim();
}

// The login limiter allows five logins per IP per 15 minutes; a restart of the local demo backend clears it.
async function login(email) {
  const response = await fetch(BASE + '/api/v1/auth/login', {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ email, password: PASSWORD }),
  });
  if (response.status === 429) {
    console.log('  login limit reached, restarting the demo backend');
    execFileSync('docker', ['restart', BACKEND], { stdio: 'ignore' });
    await waitReady();
    return login(email);
  }
  if (!response.ok) throw new Error('login failed for ' + email + ': ' + response.status);
  return (await response.json()).data.accessToken;
}

// ---------- deterministic randomness ----------
function rng(seed) {
  let h = 2166136261;
  for (const char of seed) h = Math.imul(h ^ char.charCodeAt(0), 16777619);
  return () => {
    h += 0x6d2b79f5;
    let t = h;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

// ---------- content ----------
const choice = (text, options, extra = {}) => ({ kind: 'classic', text, options, ...extra });
const typed = (type, text, extra) => ({ kind: 'typed', type, text, ...extra });

const quizzes = [
  { key: 'geo', owner: 'aysel', title: 'Azərbaycan coğrafiyası', category: 'Coğrafiya',
    description: 'Çaylar, dağlar və şəhərlər haqqında qısa test.',
    settings: { visibility: 'PUBLIC', ratingsEnabled: true, mode: 'ASSESSMENT', difficulty: 'EASY', rankedEnabled: true, reviewPolicy: 'NEVER', tags: ['coğrafiya', 'azərbaycan'] },
    questions: [
      choice('Azərbaycanın paytaxtı hansı şəhərdir?', ['Bakı', 'Gəncə', 'Sumqayıt', 'Şəki']),
      choice('Azərbaycanın ən uzun çayı hansıdır?', ['Kür', 'Araz', 'Samur', 'Qanıx']),
      choice('Bazardüzü zirvəsi hansı dağ sistemindədir?', ['Böyük Qafqaz', 'Kiçik Qafqaz', 'Talış dağları', 'Zəngəzur']),
      choice('Göygöl milli parkı hansı şəhərə yaxındır?', ['Gəncə', 'Lənkəran', 'Quba', 'Naxçıvan']),
      choice('Xəzər dənizi Azərbaycanın hansı tərəfindədir?', ['Şərq', 'Qərb', 'Şimal', 'Cənub']),
      typed('SINGLE_CHOICE', 'Şəkildəki zolaqlar hansı ölkənin bayrağının rənglərini göstərir?', { points: 1, image: true,
        options: ['Azərbaycan', 'Türkiyə', 'Gürcüstan', 'Özbəkistan'] }),
    ] },
  { key: 'math', owner: 'aysel', title: 'Riyaziyyat: kəsrlər və faizlər', category: 'Riyaziyyat',
    description: 'Kəsrlər, faizlər və onluq kəsrlər üzrə 6 sual. Vaxt: 10 dəqiqə.',
    settings: { visibility: 'PUBLIC', ratingsEnabled: true, mode: 'ASSESSMENT', difficulty: 'MEDIUM', rankedEnabled: true, reviewPolicy: 'NEVER', timeLimitSec: 600, passingPercent: 60, tags: ['riyaziyyat', 'kəsrlər'] },
    questions: [
      typed('SINGLE_CHOICE', 'Bir bütünün 3/4 hissəsi neçə faizdir?', { points: 1, options: ['75%', '34%', '43%', '80%'] }),
      typed('MULTIPLE_CHOICE', 'Hansı kəsrlər 1/2-yə bərabərdir?', { points: 2, options: ['2/4', '3/6', '2/3', '4/10'], correct: ['2/4', '3/6'] }),
      typed('NUMERIC', '120-nin 25%-i neçədir?', { points: 2, target: 30, tolerance: 0 }),
      typed('TRUE_FALSE', '0,5 və 1/2 eyni ədəddir.', { points: 1, answer: true }),
      typed('NUMERIC', '2/5 kəsrini onluq kəsr kimi yazın.', { points: 1, target: 0.4, tolerance: 0.001 }),
      typed('SINGLE_CHOICE', 'Hansı kəsr ən böyükdür?', { points: 1, options: ['3/4', '2/3', '5/8', '7/12'] }),
    ] },
  { key: 'lit', owner: 'aysel', title: 'Ədəbiyyat: Nizami Gəncəvi', category: 'Ədəbiyyat',
    description: 'Məşq rejimi: hər cavabdan sonra izahı görürsən.',
    settings: { visibility: 'PUBLIC', ratingsEnabled: true, mode: 'PRACTICE', difficulty: 'EASY', reviewPolicy: 'IMMEDIATE', practiceFeedback: true, tags: ['ədəbiyyat', 'nizami'] },
    questions: [
      typed('SHORT_ANSWER', 'Nizami Gəncəvinin beş poemadan ibarət əsəri necə adlanır?', { points: 1, acceptedAnswers: ['Xəmsə', 'Xamsa'], caseSensitive: false,
        explanation: '"Xəmsə" ərəbcə "beşlik" deməkdir.' }),
      typed('MATCHING', 'Poemaları mövzuları ilə uyğunlaşdırın.', { points: 3, pairs: [['Leyli və Məcnun', 'Məhəbbət'], ['İskəndərnamə', 'Müdrik hökmdar'], ['Yeddi gözəl', 'Bəhram Gur']] }),
      typed('SINGLE_CHOICE', 'Nizami Gəncəvi hansı əsrdə yaşamışdır?', { points: 1, options: ['XII əsr', 'X əsr', 'XV əsr', 'XVIII əsr'], explanation: 'Şair təxminən 1141–1209-cu illərdə yaşamışdır.' }),
      typed('TRUE_FALSE', '"Sirlər xəzinəsi" Xəmsənin ilk poemasıdır.', { points: 1, answer: true }),
      typed('MULTIPLE_CHOICE', 'Hansı əsərlər Xəmsəyə daxildir?', { points: 2, options: ['Xosrov və Şirin', 'Yeddi gözəl', 'Kitabi-Dədə Qorqud', 'Koroğlu'], correct: ['Xosrov və Şirin', 'Yeddi gözəl'] }),
    ] },
  { key: 'info', owner: 'aysel', title: 'İnformatika əsasları', category: 'İnformatika',
    description: 'Kompüter və internetin əsas anlayışları. Vaxt: 5 dəqiqə.',
    settings: { visibility: 'PUBLIC', ratingsEnabled: true, mode: 'ASSESSMENT', difficulty: 'HARD', rankedEnabled: true, reviewPolicy: 'NEVER', timeLimitSec: 300, tags: ['informatika'] },
    questions: [
      choice('Bir baytda neçə bit var?', ['8', '4', '16', '32']),
      choice('HTML nə üçün istifadə olunur?', ['Veb səhifənin strukturu', 'Verilənlər bazası', 'Əməliyyat sistemi', 'Şəbəkə kabeli']),
      choice('Hansı ədəd ikilik say sistemində yazılıb?', ['1011', '1021', '1210', '2101']),
      choice('CPU nəyin qısaltmasıdır?', ['Central Processing Unit', 'Computer Personal Unit', 'Central Program Utility', 'Core Power Unit']),
      choice('Hansı proqramlaşdırma dili deyil?', ['HTTP', 'Python', 'Java', 'C++']),
    ] },
  { key: 'essay', owner: 'aysel', title: 'Xəzər dənizinin ekologiyası', category: 'Ekologiya',
    description: 'Sinif tapşırığı: iki qısa sual və bir esse.',
    settings: { visibility: 'CLASSROOM', mode: 'ASSESSMENT', difficulty: 'MEDIUM', reviewPolicy: 'IMMEDIATE', tags: ['ekologiya'] },
    questions: [
      choice('Xəzər dənizi hansı növ su hövzəsidir?', ['Göl', 'Okean', 'Körfəz', 'Çay']),
      choice('Xəzərə tökülən ən böyük çay hansıdır?', ['Volqa', 'Kür', 'Ural', 'Terek']),
      typed('ESSAY', 'Xəzər dənizinin ekoloji problemlərini və həll yollarını izah edin.', { points: 10,
        rubric: 'Problemləri adlandırır (4), səbəbləri izah edir (3), real həll təklif edir (3).' }),
    ] },
  { key: 'physics', owner: 'aysel', title: 'Fizika: hərəkət və qüvvə', category: 'Fizika', draft: true,
    description: 'Hazırlanan qaralama.', settings: { visibility: 'UNLISTED', mode: 'ASSESSMENT', difficulty: 'MEDIUM', reviewPolicy: 'IMMEDIATE' },
    questions: [
      choice('Sürətin BS vahidi hansıdır?', ['m/s', 'km', 'N', 'kq']),
      choice('Qüvvə hansı cihazla ölçülür?', ['Dinamometr', 'Termometr', 'Barometr', 'Ampermetr']),
    ] },
  { key: 'history', owner: 'reshad', title: 'Tarix: Azərbaycan Xalq Cümhuriyyəti', category: 'Tarix',
    description: '1918–1920-ci illər haqqında 5 sual.',
    settings: { visibility: 'PUBLIC', ratingsEnabled: true, mode: 'ASSESSMENT', difficulty: 'MEDIUM', rankedEnabled: true, reviewPolicy: 'NEVER', tags: ['tarix', 'axc'] },
    questions: [
      choice('Azərbaycan Xalq Cümhuriyyəti hansı ildə elan edilmişdir?', ['1918', '1920', '1991', '1905']),
      choice('AXC-nin ilk paytaxtı hansı şəhər olub?', ['Gəncə', 'Bakı', 'Şuşa', 'Naxçıvan']),
      choice('İstiqlal Bəyannaməsi hansı gün qəbul edilib?', ['28 may', '18 oktyabr', '20 yanvar', '15 iyun']),
      choice('Məhəmməd Əmin Rəsulzadə hansı qurumun sədri olub?', ['Milli Şura', 'Nazirlər Şurası', 'Hərbi nazirlik', 'Bakı Duması']),
      choice('AXC dövründə hansı universitet təsis edilib?', ['Bakı Dövlət Universiteti', 'ADA Universiteti', 'Xəzər Universiteti', 'Bakı Ali Neft Məktəbi']),
    ] },
  { key: 'chem', owner: 'reshad', title: 'Kimya: maddələr və elementlər', category: 'Kimya',
    description: 'Yalnız kodla qoşulmaq olar. Cavab icmalı dərhal açılır.',
    settings: { visibility: 'UNLISTED', mode: 'ASSESSMENT', difficulty: 'EASY', reviewPolicy: 'IMMEDIATE', tags: ['kimya'] },
    questions: [
      choice('Suyun kimyəvi formulu hansıdır?', ['H2O', 'CO2', 'O2', 'NaCl']),
      choice('Hansı element nəcib qazdır?', ['Neon', 'Natrium', 'Kalium', 'Kalsium']),
      choice('Dövri sistemdə birinci element hansıdır?', ['Hidrogen', 'Helium', 'Litium', 'Oksigen']),
      choice('Xörək duzunun kimyəvi adı nədir?', ['Natrium xlorid', 'Kalium nitrat', 'Kalsium karbonat', 'Maqnezium oksid']),
      choice('pH dəyəri 7 olan məhlul necə adlanır?', ['Neytral', 'Turş', 'Qələvi', 'Duzlu']),
    ] },
];

const teachers = [
  { key: 'aysel', name: 'Aysel Məmmədova', email: 'aysel.mammadova@demo.test' },
  { key: 'reshad', name: 'Rəşad Əliyev', email: 'reshad.aliyev@demo.test' },
];
// Skill is the chance of answering a question correctly; offsets spread finished attempts over past UTC days.
const students = [
  { key: 'kamran', name: 'Kamran Quliyev', email: 'kamran.quliyev@demo.test', alias: 'Kamran', skill: .82, days: [0, 1, 2, 3, 4] },
  { key: 'nigar', name: 'Nigar Həsənova', email: 'nigar.hasanova@demo.test', alias: 'NigarStar', skill: .95, days: [1, 3, 6, 9, 12] },
  { key: 'elvin', name: 'Elvin Babayev', email: 'elvin.babayev@demo.test', alias: 'ElvinX', skill: .86, days: [0, 2, 5, 8, 20] },
  { key: 'leyla', name: 'Leyla İsmayılova', email: 'leyla.ismayilova@demo.test', alias: 'Leyla', skill: .74, days: [0, 1, 2, 10, 15] },
  { key: 'murad', name: 'Murad Rzayev', email: 'murad.rzayev@demo.test', alias: 'MuradM', skill: .63, days: [4, 5, 6, 7, 25] },
  { key: 'sabina', name: 'Səbinə Kərimova', email: 'sabina.karimova@demo.test', alias: 'Səbinə', skill: .52, days: [2, 9, 16, 23, 30] },
  { key: 'tural', name: 'Tural Nəsirov', email: 'tural.nasirov@demo.test', alias: 'TuralT', skill: .38, days: [0, 11, 22, 33, 40] },
];
const admin = { name: 'Platforma admini', email: 'admin@demo.test' };
const essays = [
  'Xəzərin əsas problemləri neft çirklənməsi, səviyyənin enməsi və balıq ehtiyatlarının azalmasıdır. Səbəblər sənaye tullantıları və brakonyerlikdir. Həll üçün təmizləyici qurğular və ciddi nəzarət lazımdır.',
  'Dənizə axıdılan çirkab suları ən böyük təhlükədir. Çaylar vasitəsilə gələn tullantılar da artır. Mən hesab edirəm ki, ölkələr birgə monitorinq aparmalıdır.',
  'Nərə balıqlarının sayı azalır, çünki ovlanma çoxdur. Qadağalar və balıqartırma zavodları kömək edə bilər.',
  'Xəzər dənizində plastik tullantılar çoxdur. Sahildə təmizlik aksiyaları keçirmək olar.',
  'Neft hasilatı dənizi çirkləndirir. Daha təmiz texnologiyalar istifadə edilməlidir.',
];

// ---------- media: a three-stripe flag image (blue, red, green), encoded as PNG without dependencies ----------
function flagPng(width = 240, height = 120) {
  const rows = [];
  for (let y = 0; y < height; y++) {
    const color = y < height / 3 ? [0, 181, 226] : y < 2 * height / 3 ? [239, 51, 64] : [80, 158, 47];
    rows.push(Buffer.from([0, ...Array.from({ length: width }, () => color).flat()]));
  }
  const chunk = (type, data) => {
    const length = Buffer.alloc(4); length.writeUInt32BE(data.length);
    const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(Buffer.concat([Buffer.from(type), data])));
    return Buffer.concat([length, Buffer.from(type), data, crc]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0); header.writeUInt32BE(height, 4); header[8] = 8; header[9] = 2;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', header),
    chunk('IDAT', deflateSync(Buffer.concat(rows))), chunk('IEND', Buffer.alloc(0))]);
}

// ---------- authoring ----------
function rotate(list, by) {
  return list.map((_, index) => list[(index + by) % list.length]);
}

function questionBody(question, index, revision, mediaId) {
  if (question.kind === 'classic') {
    // The first listed option is correct; rotate so the key is not always "A".
    return { text: question.text, options: rotate(question.options.map((text, i) => ({ text, correct: i === 0 })), index % 4), revision };
  }
  const body = { type: question.type, text: question.text, points: question.points ?? 1, explanation: question.explanation ?? null, revision };
  if (question.type === 'SINGLE_CHOICE') body.options = rotate(question.options.map((text, i) => ({ text, correct: i === 0 })), index % 4);
  if (question.type === 'MULTIPLE_CHOICE') body.options = question.options.map(text => ({ text, correct: question.correct.includes(text) }));
  if (question.type === 'TRUE_FALSE') body.options = [{ text: 'Doğru', correct: question.answer }, { text: 'Yanlış', correct: !question.answer }];
  if (question.type === 'SHORT_ANSWER') Object.assign(body, { acceptedAnswers: question.acceptedAnswers, caseSensitive: question.caseSensitive });
  if (question.type === 'NUMERIC') Object.assign(body, { target: question.target, tolerance: question.tolerance });
  if (question.type === 'MATCHING') body.pairs = question.pairs.map(([left, right]) => ({ left, right }));
  if (question.type === 'ESSAY') body.rubric = question.rubric;
  if (mediaId) body.mediaId = mediaId;
  return body;
}

async function author(quiz, token) {
  const created = await api('POST', '/quizzes', { token, body: { title: quiz.title, category: quiz.category } });
  const path = '/quizzes/' + created.id;
  let revision = (await api('PATCH', path + '/draft', { token, body: { revision: 0, description: quiz.description, language: 'AZ', ...quiz.settings } })).revision;
  for (const [index, question] of quiz.questions.entries()) {
    let mediaId = null;
    if (question.image) {
      const form = new FormData();
      form.append('file', new Blob([flagPng()], { type: 'image/png' }), 'bayraq.png');
      mediaId = (await api('POST', '/media', { token, form })).id;
    }
    revision = (await api('POST', path + '/draft/questions', { token, body: questionBody(question, index, revision, mediaId) })).revision;
  }
  if (quiz.draft) return { ...quiz, id: created.id };
  const published = await api('POST', path + '/publish', { token, body: { revision } });
  return { ...quiz, id: created.id, code: published.code, versionId: published.versionId };
}

// ---------- playing ----------
function pick(list, random) {
  return list[Math.floor(random() * list.length)];
}

/** Builds an answer for a player question from the authored key; wrong answers are plausible distractors. */
function answerFor(quiz, playerQuestion, right, random, essayText) {
  const key = quiz.questions.find(item => item.text === playerQuestion.text);
  const option = text => playerQuestion.options.find(item => item.text === text)?.id;
  const wrongOption = correctTexts => pick(playerQuestion.options.filter(item => !correctTexts.includes(item.text)), random).id;
  if (key.kind === 'classic' || key.type === 'SINGLE_CHOICE') {
    const optionId = right ? option(key.options[0]) : wrongOption([key.options[0]]);
    return key.kind === 'classic' ? { optionId } : { type: 'SINGLE_CHOICE', optionId };
  }
  switch (key.type) {
    case 'TRUE_FALSE': return { type: 'TRUE_FALSE', optionId: option((right === key.answer) ? 'Doğru' : 'Yanlış') };
    case 'MULTIPLE_CHOICE': return { type: 'MULTIPLE_CHOICE', optionIds: (right ? key.correct : [key.correct[0], key.options.find(text => !key.correct.includes(text))]).map(option) };
    case 'NUMERIC': return { type: 'NUMERIC', value: right ? key.target : key.target + 3 };
    case 'SHORT_ANSWER': return { type: 'SHORT_ANSWER', text: right ? key.acceptedAnswers[0] : 'Divan' };
    case 'MATCHING': {
      const rights = playerQuestion.right ?? [];
      const correct = Object.fromEntries(key.pairs.map(([left, target]) => [
        playerQuestion.left.find(item => item.text === left).id, rights.find(item => item.text === target).id]));
      if (right) return { type: 'MATCHING', pairs: correct };
      const lefts = Object.keys(correct);
      const values = lefts.map(id => correct[id]);
      return { type: 'MATCHING', pairs: Object.fromEntries(lefts.map((id, i) => [id, values[(i + 1) % values.length]])) };
    }
    case 'ESSAY': return { type: 'ESSAY', text: essayText ?? 'Qısa cavab.' };
    default: throw new Error('Unsupported type ' + key.type);
  }
}

async function play(quiz, started, skill, seed, { submit = true, answerCount, essayText } = {}) {
  const random = rng(seed);
  const progress = await api('GET', '/attempts/' + started.attemptId, { token: started.attemptToken });
  const questions = answerCount === undefined ? progress.questions : progress.questions.slice(0, answerCount);
  for (const question of questions) {
    const body = answerFor(quiz, question, random() < skill, random, essayText);
    await api('PUT', `/attempts/${started.attemptId}/answers/${question.id}`, { token: started.attemptToken, body });
  }
  if (submit) await api('POST', `/attempts/${started.attemptId}/submit`, { token: started.attemptToken });
  return started.attemptId;
}

// ---------- live quiz ----------
async function runLive(token, quiz, players) {
  const session = await api('POST', '/live/sessions', { token, body: { quizVersionId: quiz.versionId, roundTimeSec: 30, maxParticipants: 20, reviewEnabled: true } });
  const joined = [];
  for (const [name, skill] of players) {
    joined.push({ ...(await api('POST', '/live/join/' + session.pin, { body: { displayName: name } })), skill, random: rng('live' + name) });
  }
  let snapshot = await api('GET', `/live/sessions/${session.id}/host`, { token });
  snapshot = await api('POST', `/live/sessions/${session.id}/start`, { token, body: { sequence: snapshot.sequence } });
  for (;;) {
    for (const player of joined) {
      const view = await api('GET', `/live/sessions/${session.id}/participant`, { token: player.participantToken });
      const answer = answerFor(quiz, view.question, player.random() < player.skill, player.random);
      await api('POST', `/live/sessions/${session.id}/rounds/${snapshot.roundId}/answer`, { token: player.participantToken, body: answer.type ? answer : { type: 'SINGLE_CHOICE', ...answer } });
    }
    // The server closes a round by itself once every participant has answered, which advances the sequence.
    snapshot = await api('GET', `/live/sessions/${session.id}/host`, { token });
    if (snapshot.state === 'QUESTION_OPEN') {
      snapshot = await api('POST', `/live/sessions/${session.id}/rounds/${snapshot.roundId}/close`, { token, body: { sequence: snapshot.sequence } });
    }
    snapshot = await api('POST', `/live/sessions/${session.id}/rounds/${snapshot.roundId}/reveal`, { token, body: { sequence: snapshot.sequence } });
    if (snapshot.lastRound) break;
    snapshot = await api('POST', `/live/sessions/${session.id}/next`, { token, body: { sequence: snapshot.sequence } });
  }
  await api('POST', `/live/sessions/${session.id}/finish`, { token, body: { sequence: snapshot.sequence } });
  return session;
}

// ---------- main ----------
async function main() {
  await waitReady();
  console.log('Seeding demo data into ' + BASE);
  for (const account of [...teachers, admin]) {
    const response = await fetch(BASE + '/api/v1/auth/register', { method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ name: account.name, email: account.email, password: PASSWORD }) });
    if (response.status === 409) throw new Error('Demo data already exists. Reset the demo database first (see README).');
    if (!response.ok) throw new Error('register ' + account.email + ' -> ' + response.status);
  }
  for (const student of students) {
    await api('POST', '/auth/register/student', { body: { name: student.name, email: student.email, password: PASSWORD } });
  }
  sql(`update users set role = 'SUPER_ADMIN' where email = '${admin.email}';`);

  const tokens = {};
  for (const account of [...teachers, ...students]) tokens[account.key] = await login(account.email);
  for (const student of students) {
    await api('PATCH', '/students/me/profile', { token: tokens[student.key], body: { alias: student.alias, leaderboardOptIn: true, dailyGoalType: 'QUIZZES', dailyGoalValue: 2 } });
  }

  console.log('Authoring quizzes');
  const byKey = {};
  for (const quiz of quizzes) byKey[quiz.key] = await author(quiz, tokens[quiz.owner]);

  const bank = await api('POST', '/question-banks', { token: tokens.aysel, body: { name: 'Coğrafiya sual bankı', description: 'Gələcək testlər üçün suallar' } });
  for (const [index, question] of quizzes[0].questions.slice(0, 4).entries()) {
    await api('POST', `/question-banks/${bank.id}/questions`, { token: tokens.aysel,
      body: { ...questionBody(typed('SINGLE_CHOICE', question.text, { options: question.options }), index, 0), revision: undefined, difficulty: 'EASY' } });
  }

  console.log('Students play public quizzes');
  const finished = {};
  for (const student of students) {
    finished[student.key] = [];
    for (const key of ['geo', 'math', 'info', 'history', 'lit']) {
      const started = await api('POST', `/students/me/play/${byKey[key].code}/start`, { token: tokens[student.key], body: {} });
      finished[student.key].push(await play(byKey[key], started, student.skill, student.key + key));
    }
  }
  const retry = await api('POST', `/students/me/play/${byKey.geo.code}/start`, { token: tokens.leyla, body: {} });
  finished.leyla.push(await play(byKey.geo, retry, .95, 'leyla-retry'));
  const unfinished = await api('POST', `/students/me/play/${byKey.chem.code}/start`, { token: tokens.kamran, body: {} });
  await play(byKey.chem, unfinished, .9, 'kamran-chem', { submit: false, answerCount: 2 });
  for (const [name, skill] of [['Aydın', .8], ['Günay', .6], ['Fərid', .4]]) {
    const started = await api('POST', `/play/${byKey.chem.code}/start`, { body: { playerName: name } });
    await play(byKey.chem, started, skill, 'guest' + name);
  }

  console.log('Ratings, bookmarks and a report');
  for (const [index, student] of students.entries()) {
    for (const key of ['geo', 'math', 'history']) {
      await api('PUT', `/discover/quizzes/${byKey[key].id}/rating`, { token: tokens[student.key], body: { rating: 5 - ((index + key.length) % 3) } });
    }
  }
  for (const key of ['lit', 'info']) await api('PUT', `/students/me/bookmarks/${byKey[key].id}`, { token: tokens.kamran });
  await api('POST', `/discover/quizzes/${byKey.history.id}/reports`, { token: tokens.tural, body: { reason: 'MISLEADING' } });

  console.log('Classroom, assignments and grading');
  const room = await api('POST', '/classrooms', { token: tokens.aysel, body: { name: '10-A sinfi', description: 'Coğrafiya və ekologiya dərsləri', joinPolicy: 'OPEN' } });
  for (const student of students) await api('POST', '/classrooms/join', { token: tokens[student.key], body: { code: room.inviteCode } });
  const due = new Date(Date.now() + 3 * 86_400_000).toISOString();
  const mathTask = await api('POST', `/classrooms/${room.id}/assignments`, { token: tokens.aysel,
    body: { title: 'Kəsrlər: ev tapşırığı', instructions: 'Testi bir dəfə işləyin.', quizVersionId: byKey.math.versionId, dueAt: due, attemptsAllowed: 2, gradePolicy: 'BEST' } });
  await api('POST', `/assignments/${mathTask.id}/publish`, { token: tokens.aysel });
  const essayTask = await api('POST', `/classrooms/${room.id}/assignments`, { token: tokens.aysel,
    body: { title: 'Xəzər esse tapşırığı', instructions: 'Esse 5–8 cümlə olsun.', quizVersionId: byKey.essay.versionId, dueAt: due, attemptsAllowed: 1, gradePolicy: 'LATEST' } });
  await api('POST', `/assignments/${essayTask.id}/publish`, { token: tokens.aysel });
  for (const student of students.slice(0, 5)) {
    const started = await api('POST', `/assignments/${mathTask.id}/start`, { token: tokens[student.key] });
    await play(byKey.math, started, student.skill, student.key + 'task');
  }
  for (const [index, student] of students.slice(0, 5).entries()) {
    const started = await api('POST', `/assignments/${essayTask.id}/start`, { token: tokens[student.key] });
    await play(byKey.essay, started, student.skill, student.key + 'essay', { essayText: essays[index] });
  }
  const pending = await api('GET', '/teacher/grading?status=PENDING&size=50', { token: tokens.aysel });
  const feedback = ['Çox yaxşı, həll yolları konkretdir.', 'Yaxşı, səbəbləri daha ətraflı yazın.', 'Fikir doğrudur, amma qısadır.'];
  for (const [index, item] of pending.content.slice(0, 3).entries()) {
    await api('PUT', `/teacher/grading/answers/${item.id}`, { token: tokens.aysel,
      body: { revision: item.revision, points: [9, 7, 5][index], feedback: feedback[index], reason: 'İlk qiymət' } });
  }

  console.log('Live quizzes');
  const finishedLive = await runLive(tokens.aysel, byKey.geo, [['Kamran', .82], ['Nigar', .95], ['Elvin', .86], ['Səbinə', .5]]);
  const lobby = await api('POST', '/live/sessions', { token: tokens.aysel, body: { quizVersionId: byKey.info.versionId, roundTimeSec: 20, maxParticipants: 30, reviewEnabled: true } });
  await api('POST', `/live/sessions/${lobby.id}/invitations`, { token: tokens.aysel, body: { classroomId: room.id } });

  console.log('Spreading finished attempts over past days');
  const shifts = students.flatMap(student => finished[student.key].map((id, index) => [id, student.days[index % student.days.length]]))
    .filter(([, days]) => days > 0);
  const values = shifts.map(([id, days]) => `('${id}'::uuid, ${days})`).join(',');
  sql(`begin;
    with shift(id, days) as (values ${values})
    update attempts a set started_at = a.started_at - make_interval(days => s.days), finished_at = a.finished_at - make_interval(days => s.days),
      expires_at = a.expires_at - make_interval(days => s.days) from shift s where a.id = s.id;
    with shift(id, days) as (values ${values})
    update attempt_answers x set answered_at = x.answered_at - make_interval(days => s.days),
      first_answered_at = x.first_answered_at - make_interval(days => s.days) from shift s where x.attempt_id = s.id;
    with shift(id, days) as (values ${values})
    update ranked_credits c set finished_at = c.finished_at - make_interval(days => s.days) from shift s where c.attempt_id = s.id;
    commit;`);
  for (const student of students) await api('GET', '/students/me/achievements', { token: tokens[student.key] });
  // Seeding spends most of the in-memory login budget; a restart gives the person exploring a fresh one.
  execFileSync('docker', ['restart', BACKEND], { stdio: 'ignore' });
  await waitReady();

  const credentials = [
    '# QuizHub demo hesabları', '',
    `Ünvan: http://localhost:5173 və ya http://localhost:5174 (frontend demo rejimində, backend ${BASE})`, '',
    `Bütün hesabların parolu: \`${PASSWORD}\``, '',
    '| Rol | Ad | E-poçt |', '|---|---|---|',
    ...teachers.map(t => `| Müəllim | ${t.name} | ${t.email} |`),
    ...students.map(s => `| Tələbə | ${s.name} (${s.alias}) | ${s.email} |`),
    `| Admin | ${admin.name} | ${admin.email} |`, '',
    '## Kodlar', '',
    ...quizzes.filter(q => !q.draft).map(q => `- ${q.title}: \`${byKey[q.key].code}\``),
    `- Sinif "10-A sinfi" dəvət kodu: \`${room.inviteCode}\``,
    `- Canlı oyun (gözləmə otağı): PIN \`${lobby.pin}\`; bitmiş oyun PIN \`${finishedLive.pin}\``, '',
    'Kamran Quliyev əsas demo tələbədir: 5 günlük seriya, yarımçıq kimya testi, sinif tapşırıqları və seçilmişlər var.', '',
  ].join('\n');
  writeFileSync(OUTPUT, credentials, 'utf8');
  console.log('\nDone. Accounts and codes were written to ' + OUTPUT);
}

main().catch(error => {
  console.error('\nSeeding failed: ' + error.message);
  process.exit(1);
});
