/*
 * Lets the web send every request once, with sample input, into a fake network, and writes down what it sent. SameAsksTest holds the phone to it.
 * Run it after a change to the web's requests:
 *
 *   node android/app/src/test/same-asks/record.mjs [folder of the web app]
 */
import { writeFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const web = process.argv[2] ? pathToFileURL(resolve(process.argv[2]) + '/') : new URL('../../../../../web/', import.meta.url)
const { build } = createRequire(new URL('package.json', web))('esbuild')
const bundle = await build({
  stdin: {
    contents: "export * from './src/client/lg/views/lg-fetch.ts'; export { tellAttempt } from './src/client/steward/work-helpers.ts'",
    resolveDir: fileURLToPath(web), loader: 'ts',
  },
  bundle: true, write: false, format: 'cjs', platform: 'node', logLevel: 'error', external: ['react', 'react-dom'],
})
const loaded = { exports: {} }
globalThis.window ??= new EventTarget()
const baseRequire = createRequire(new URL('package.json', web))
const stubRequire = (id) => (id === 'react' || id === 'react-dom' ? {} : baseRequire(id))
new Function('module', 'exports', 'require', bundle.outputFiles[0].text)(loaded, loaded.exports, stubRequire)
const w = loaded.exports

let sent
globalThis.fetch = async (url, init = {}) => {
  const { pathname, searchParams } = new URL(String(url), 'http://kin/')
  sent = { method: init.method ?? 'GET', path: pathname.replace(/^\/api\/kin\//, ''), query: Object.fromEntries(searchParams), body: init.body ? JSON.parse(init.body) : null }
  return new Response('{}', { headers: { 'content-type': 'application/json' } })
}
/** The number of a request is new each time. */
Object.defineProperty(globalThis.crypto, 'randomUUID', { value: () => 'request-1' })

/** The place in which the table was sent: SameAsksTest has the same. */
const iso = (wallClock) => new Date(wallClock + '+08:00').toISOString()
const tell = (item, text, target, nod) => {
  const { body } = w.tellAttempt(item, text, target, nod)
  return w.tellWork(body.text === undefined ? body : { ...body, message: undefined, expectedSeatRev: body.target && body.target !== 'all' ? body.expectedSeatRev ?? 0 : undefined })
}
const work = { id: 'work_1', expectedGeneration: 2 }
const room = { id: 'work_1', generation: 2, swarm: true, seatStates: [{ specialistId: 'codex', seatRev: 3, mode: 'human-approve' }] }
const person = 'person:maya', owner = 'person:person_a'

const table = {
  // 此刻
  'reading': () => w.fetchOwnerState(),
  'correct': () => w.postOwnerState({ action: 'correct', axis: 'energy', band: 'low', note: '没睡好' }),
  'correct without a note': () => w.postOwnerState({ action: 'correct', axis: 'load', band: 'high' }),
  'take one back': () => w.postOwnerState({ action: 'clear-correction', axis: 'company' }),
  'take all back': () => w.postOwnerState({ action: 'clear-correction' }),
  'not today': () => w.postOwnerState({ action: 'opt-out-today', enabled: true }),

  // 日子
  'a month': () => w.getCalendar(iso('2026-11-30T00:00'), iso('2027-01-11T00:00')),
  'the week to come': () => w.getCalendar(iso('2026-12-30T00:00'), iso('2027-01-07T00:00'), true),
  'the story of a day': () => w.fetchDayTimeline('2026-12-30'),
  'add a plan': () => w.updateCalendar({ daily: { day: '2026-12-31', time: '09:30', text: '寄信', recipient: 'own', remindBeforeMinutes: 15 } }),
  'add a plan without an hour': () => w.updateCalendar({ daily: { day: '2026-12-31', time: undefined, text: '寄信', recipient: 'own', remindBeforeMinutes: 0 } }),
  'add a reminder': () => w.updateCalendar({ text: '喝水', at: iso('2026-12-31T15:00'), until: null, recipient: owner, remindBeforeMinutes: 0 }),
  'add a span': () => w.updateCalendar({ text: '去海边', from: '2027-01-02', to: '2027-01-05', recipient: owner, remindBeforeMinutes: 0 }),
  'change a plan': () => w.updateCalendar({ kind: 'edit', id: 'daily_1', entryKind: 'daily', title: '寄两封信', date: '2026-12-31', recipient: 'own', remindBeforeMinutes: 5, at: '2026-12-31T10:00' }),
  'take the hour from a plan': () => w.updateCalendar({ kind: 'edit', id: 'daily_1', entryKind: 'daily', title: '寄信', date: '2026-12-31', recipient: 'own', remindBeforeMinutes: 0, at: '' }),
  'change a reminder': () => w.updateCalendar({ kind: 'edit', id: 'rem_1', entryKind: 'reminder', title: '喝茶', date: '2026-12-31', recipient: person, remindBeforeMinutes: 10, at: iso('2026-12-31T16:00'), until: '2027-01-02' }),
  'change a span': () => w.updateCalendar({ kind: 'edit', id: 'mark_1', entryKind: 'mark', title: '去山里', date: '2027-01-03', recipient: owner, remindBeforeMinutes: 0, to: '2027-01-06' }),
  'move a plan': () => w.updateCalendar({ kind: 'edit', id: 'daily_1', entryKind: 'daily', date: '2027-01-01', at: '2027-01-01T08:00' }),
  'move a reminder': () => w.updateCalendar({ kind: 'edit', id: 'rem_1', entryKind: 'reminder', date: '2027-01-01', at: iso('2027-01-01T08:00') }),
  'move a span': () => w.updateCalendar({ kind: 'edit', id: 'mark_1', entryKind: 'mark', date: '2027-01-04', to: '2027-01-07' }),
  'finish a plan': () => w.updateCalendar({ toggleDaily: 'daily_1', done: true }),
  'remove a plan': () => w.updateCalendar({ removeDaily: 'daily_1' }),
  'remove a reminder': () => w.updateCalendar({ removeReminder: 'rem_1' }),
  'remove a span': () => w.updateCalendar({ unmark: 'mark_1' }),
  'remove something scheduled': () => w.updateCalendar({ remove: 'sch_1' }),
  'add a routine': () => w.updateCalendar({ kind: 'routine', action: 'create', active: true, title: '晨跑', rule: 'FREQ=DAILY;BYHOUR=7;BYMINUTE=30', recipient: owner }),
  'change a routine': () => w.updateCalendar({ kind: 'routine', action: 'update', id: 'sch_1', title: '夜跑', rule: 'FREQ=WEEKLY;BYDAY=MO,TH;BYHOUR=20;BYMINUTE=0', recipient: person }),
  'pause a routine': () => w.updateCalendar({ kind: 'routine', action: 'toggle', id: 'sch_1', active: false }),
  'skip a routine': () => w.updateCalendar({ kind: 'routine', action: 'skip-next', id: 'sch_1' }),
  'skip it after all not': () => w.updateCalendar({ kind: 'routine', action: 'unskip-next', id: 'sch_1' }),
  'remove a routine': () => w.updateCalendar({ kind: 'routine', action: 'delete', id: 'sch_1' }),
  'add a cycle': () => w.updateCalendar({ kind: 'cycle', action: 'create', lastStart: '2026-12-07', title: '生理期', recipient: owner, priorDays: 28, durationDays: 5, leadDays: null, remindTime: '09:30', note: '备好热水袋' }),
  'log a day': () => w.updateCalendar({ kind: 'cycle', action: 'log', id: 'cyc_1', date: '2026-12-28' }),
  'change a cycle': () => w.updateCalendar({ kind: 'cycle', action: 'update', id: 'cyc_1', title: '生理期', recipient: person, priorDays: 30, durationDays: 6, leadDays: 2, remindTime: '08:00', note: '' }),
  'change only its length': () => w.updateCalendar({ kind: 'cycle', action: 'update', id: 'cyc_1', priorDays: 27 }),
  'leave the time to her': () => w.updateCalendar({ kind: 'cycle', action: 'update', id: 'cyc_1', leadDays: null }),
  'pause a cycle': () => w.updateCalendar({ kind: 'cycle', action: 'update', id: 'cyc_1', paused: true }),
  'remove a cycle': () => w.updateCalendar({ kind: 'cycle', action: 'delete', id: 'cyc_1' }),
  'let a wish go': () => w.archiveDesires({ id: 'wish_1' }),

  // 书页
  'take an outing back': () => w.stopOuting('exploration'),
  'stop making': () => w.stopOuting('creation'),
  'the way she goes out': () => w.saveExploreControls({ paused: false, directions: ['植物', '老唱片'], frequency: 'normal', minIntervalMinutes: 90 }),
  'let her stay in': () => w.saveExploreControls({ paused: true }),
  'answer a diary page': () => w.replyDiary('ref_1', '我也喜欢那天'),
  'seal a letter': () => w.sealLetter('给一年后的你', '2027-06-01'),
  'open a letter': () => w.readLetter('letter_1'),
  'add a sticker': () => w.uploadMeme({ dataUrl: 'data:image/png;base64,iVBORw0KGgo=', filename: 'cat.png', description: '困了', tags: ['猫', '晚安'] }),
  'change a sticker': () => w.updateMeme({ id: 'meme_1', description: '醒了', tags: ['猫'] }),
  'remove a sticker': () => w.deleteMeme('meme_1'),
  'take a trait back': () => w.revokeTrait({ id: 'trait_1', revision: 3, text: '其实喜欢早起', reason: '说反了' }),
  'take a trait back without words': () => w.revokeTrait({ id: 'trait_1', revision: 3 }),
  'tidy the traits': () => w.consolidateTraits(),

  // 记忆
  'search': () => w.recallMemories('温室'),
  'correct a memory': () => w.correctMemory({ id: 'mem_1', text: '住在温哥华', memory: '住在多伦多' }),
  'topics': () => w.getMemoryTopics(),
  'stories': () => w.getMemoryEvents(),
  'some stories': () => w.getMemoryEvents('温室', 20),
  'a story': () => w.getMemoryEvent('ev_1'),
  'correct a story': () => w.reviseMemoryEvent({ action: 'correct', id: 'ev_1', expectedRevision: 3, title: '温室丢数', text: '凌晨两点开始', reason: '时间不对' }),
  'join stories': () => w.reviseMemoryEvent({ action: 'merge', id: 'ev_1', expectedRevision: 3, targetId: 'ev_2', targetRevision: 2, reason: '同一件事' }),
  'treasure a memory': () => w.memoryAction({ action: 'memorable', id: 'mem_1', kind: 'fact' }),
  'hush a memory': () => w.memoryAction({ action: 'quiet', id: 'mem_1', kind: 'fact' }),
  'unhush a memory': () => w.memoryAction({ action: 'unquiet', id: 'mem_1', kind: 'fact' }),
  'forget a memory': () => w.memoryAction({ action: 'delete', id: 'mem_1', kind: 'fact' }),
  'what the night would do': () => w.previewMemorySleep(),
  'tidy up': () => w.runMemorySleep(),
  'bring one back': () => w.restoreMemorySleep('arch_1'),
  'wechat stories': () => w.getWeChatEvents({ status: 'all', limit: 20, offset: 0, compact: 1 }),
  'wechat stories put away': () => w.getWeChatEvents({ status: 'archived', query: '合同', limit: 20, offset: 0, compact: 1 }),
  'a wechat story': () => w.getWeChatEvent('tg_1'),
  'correct a wechat story': () => w.updateWeChatEvent({ eventId: 'tg_1', expectedRevision: 4, title: '续租', summary: '等房东回话' }),
  'put a wechat story away': () => w.updateWeChatEvent({ eventId: 'tg_1', expectedRevision: 4, status: 'archived' }),
  'join wechat stories': () => w.mergeWeChatEvents({ targetEventId: 'tg_2', expectedRevision: 2, sourceEventIds: ['tg_1'], progressNote: '同一份合同' }),
  'how the old chats are': () => w.getWeChatArchiveStatus(),
  'look into the chats': () => w.syncWeChatArchive(),

  // 人物
  'people': () => w.getPeople(),
  'save people': () => w.savePeople({
    people: [
      { id: owner, name: 'Alex', role: 'owner', proactive: true, accounts: { wechat: '@alex' }, calledAs: { [person]: '玛雅' } },
      { id: person, name: 'Maya', role: 'contact', proactive: false, accounts: { feishu: 'U1' }, nicknames: ['小玛'] },
    ],
    groups: [{ id: 'group:g', name: '温室', chats: { wechat: 'g1' }, chime: true }],
  }),
  'add a person': () => w.savePeople({
    people: [
      { id: owner, name: 'Alex', role: 'owner', proactive: true, accounts: { wechat: '@alex' }, calledAs: { [person]: '玛雅' } },
      { id: person, name: 'Maya', role: 'contact', proactive: true, accounts: { feishu: 'U1' }, nicknames: ['小玛'] },
      { name: 'Liam', role: 'contact', proactive: false, accounts: { feishu: 'U2' } },
    ],
    groups: [{ id: 'group:g', name: '温室', chats: { wechat: 'g1' }, chime: true }],
  }),
  'contact': () => w.getContact(),
  'rules': () => w.saveContact({ enabled: true, quietStart: 23, quietEnd: 7.5, maxPerDay: 3, minGapMinutes: 60, waitForReply: true, timeZone: 'Asia/Shanghai' }),
  'one rule': () => w.saveContact({ maxPerDay: 2 }),
  'try a delivery again': () => w.updateDelivery('del_1', 'retry'),
  'cancel a delivery': () => w.updateDelivery('del_1', 'cancel'),
  'it arrived': () => w.updateDelivery('del_1', 'confirm-delivered'),
  'it did not arrive': () => w.updateDelivery('del_1', 'confirm-not-delivered'),
  'clear a wait': () => w.clearContactWait(person),
  'impressions': () => w.getImpressions(),
  'add an impression': () => w.editImpression({ action: 'upsert', personId: person, id: undefined, bucket: 'recent', text: '在搬家', asOf: '2026-12-28', expiresAt: '2027-01-15', recallHint: '问起房子' }),
  'change an impression': () => w.editImpression({ action: 'upsert', personId: person, id: 'imp_1', bucket: 'preference', text: '喜欢早起', asOf: undefined, expiresAt: undefined, recallHint: undefined }),
  'remove an impression': () => w.editImpression({ action: 'delete', personId: person, id: 'imp_1' }),
  'take a suggestion': () => w.editImpression({ action: 'accept_suggestion', personId: person, id: 'imp_1' }),
  'leave a suggestion': () => w.editImpression({ action: 'dismiss_suggestion', personId: person, id: 'imp_1' }),
  'think again of somebody': () => w.refreshImpressions(person),

  // 工作室
  'tasks': () => w.getWork({ includeArchived: true }),
  'a room': () => w.getWorkRoom('work_1'),
  'the crew': () => w.getOrchestratorConfig(),
  'send it as it is': () => w.saveOrchestratorConfig({ swarmEnabled: true, claudeCnDesensitize: false, specialists: [{ id: 'codex', enabled: true }], configVersion: 4 }),
  'what is left': () => w.getOrchestratorQuota(),
  'stop': () => w.stopWork(work),
  'put away': () => w.archiveWork({ ...work, archived: true }),
  'take out': () => w.archiveWork({ ...work, archived: false }),
  'rename': () => w.renameWork({ ...work, label: '温室' }),
  'stop one run': () => w.cancelWorkRun({ ...work, runId: 'run_1' }),
  'clear the rules': () => w.clearWorkAllowRules(work),
  'open what was sealed': () => w.unsealWork({ ...work, batchId: 'batch_1' }),
  'the output of a run': () => w.getWorkOutput({ ...work, runId: 'run_1', offset: 0 }),
  'more of the output': () => w.getWorkOutput({ ...work, runId: 'run_1', offset: 4000 }),
  'how far a helper may go': () => w.setWorkSeat({ ...work, specialistId: 'codex', mode: 'kin-approve', configVersion: 4, expectedSeatRev: 3, requestId: 'request-1' }),
  'allow once': () => w.answerWork({ ...work, approvalId: 'appr_1', allow: true, scope: 'once' }),
  'allow for the task': () => w.answerWork({ ...work, approvalId: 'appr_1', allow: true, scope: 'task' }),
  'say no': () => w.answerWork({ ...work, approvalId: 'appr_1', allow: false, scope: 'once' }),
  'answer a question': () => w.replyWork({ ...work, askId: 'ask_1', requestId: 'request-1', text: '好' }),
  'tell everybody': () => tell(room, '先看日志', 'all', false),
  'tell one helper': () => tell(room, '先看日志', 'codex', true),
  'tell the only helper': () => tell({ ...room, swarm: false }, '先看日志', undefined, false),
  'launch': () => w.launchWork({ round: 'together', task: '整理相册', label: undefined, scratch: true, allowedSpecialists: undefined, enableWorktrees: false, wechatQuery: undefined, seedFiles: undefined, requestId: 'request-1' }),
  'launch in a folder': () => w.launchWork({ round: 'apart', seatModes: { codex: 'kin-approve', gemini: 'kin-approve' }, expectedConfigVersion: 9, task: '修好轮询', label: '轮询', folder: '/workspace/greenhouse-pi', allowedSpecialists: ['codex', 'gemini'], enableWorktrees: true, wechatQuery: undefined, seedFiles: undefined, requestId: 'request-1' }),
  'points in time': () => w.getCheckpoints('work_1'),
  'what going back would change': () => w.getCheckpoints('work_1', 'tree_1'),
  'go back': () => w.restoreCheckpoint('work_1', 'tree_1'),
  'the goal': () => w.getGoal('work_1'),
  'set a goal': () => w.updateGoal({ workId: 'work_1', action: 'set', condition: '测试全绿', maxTurns: 12 }),
  'rest the goal': () => w.updateGoal({ workId: 'work_1', action: 'pause' }),
  'go on with the goal': () => w.updateGoal({ workId: 'work_1', action: 'resume' }),
  'drop the goal': () => w.updateGoal({ workId: 'work_1', action: 'clear' }),
  'recipes': () => w.getRecipes('work_1'),
  'keep a recipe': () => w.saveRecipe('work_1', 'recipe_1'),

  // 对话
  'what came to mind': () => w.fetchChatProvenance('app', 'msg_1'),
  'leave a memory out': () => w.excludeChatProvenance('app', 'mem_1', true),
  'treasure what was said': () => w.postChatMessageMemory({ sessionId: 'app', messageId: 'msg_1', action: 'memorable' }),
  'hush what was said': () => w.postChatMessageMemory({ sessionId: 'app', messageId: 'msg_1', action: 'quiet' }),
  'unhush what was said': () => w.postChatMessageMemory({ sessionId: 'app', messageId: 'msg_1', action: 'unquiet' }),
  'forget what was said': () => w.postChatMessageMemory({ sessionId: 'app', messageId: 'msg_1', action: 'delete' }),
  'correct what was said': () => w.postChatMessageMemory({ sessionId: 'app', messageId: 'msg_1', action: 'correct', correction: '是周四' }),
  'whisper': () => w.streamEphemeralChat({ text: '睡不着', includeMood: true, history: [{ role: 'user', text: '在吗' }, { role: 'assistant', text: '在' }] }, {}),
  'read out': () => w.previewVoice({ text: '晚安' }),
  'try a voice': () => w.previewVoice({ text: '晚安', voiceId: 'tide' }),

  // 设置
  'rhythm': () => w.getRhythm(),
  'a livelier pace': () => w.saveRhythm({ interactionSettleSeconds: 10, idleMinMinutes: 15, idleMaxMinutes: 45, idleQuietMinutes: 120, coalesceDelivery: true, enrichmentSettleMinutes: 10, concernStaleDays: 5, preset: 'active' }),
  'settings': () => w.getSettings(),
  'no more dreams': () => w.saveFeatures({ dreams: false }),
  'cards of people': () => w.saveFeatures({ person_impressions: true }),
  'her character': () => w.savePersona('温柔一点'),
  'talk': () => w.getTalk(),
  'answer as she likes': () => w.saveTalkChoices({ replyChoice: 'autonomous' }),
  'she gets tired': () => w.saveTalkChoices({ energy: true }),
  'channels': () => w.getChannels(),
  'a voice': () => w.saveVoice({ provider: 'deepseek', voiceId: 'stella' }),
  'no voice': () => w.saveVoice({ clear: true }),
  'another place': () => w.saveAppearance({ livingGlass: { scene: 'winter-1', followDate: false } }),
  'hold the hour': () => w.saveAppearance({ livingGlass: { holdHour: 18.5 } }),
  'let the hour go': () => w.saveAppearance({ livingGlass: { holdHour: null } }),
  'hold the weather': () => w.saveAppearance({ livingGlass: { weatherOverride: 'snow' } }),
  'frosted glass': () => w.saveAppearance({ surface: 'frosted' }),
  'still': () => w.saveAppearance({ livingGlass: { motion: 'still' } }),
  'health': () => w.getHealth(),
  'look after her': () => w.checkHealth(),
  'rest until': () => w.freezeHealth(true, iso('2026-12-31T08:00')),
  'rest': () => w.freezeHealth(true, null),
  'wake her': () => w.freezeHealth(false),
}

const rows = {}
for (const [name, send] of Object.entries(table)) {
  sent = undefined
  // The empty answer is no use to some of them. What was sent, was sent.
  try { await send() } catch (error) { if (!sent) throw new Error(`${name} sent nothing`, { cause: error }) }
  rows[name] = sent
}
const lines = Object.entries(rows).map(([name, row]) => `  ${JSON.stringify(name)}: ${JSON.stringify(row)}`)
writeFileSync(new URL('../resources/web-asks.json', import.meta.url), `{\n${lines.join(',\n')}\n}\n`)
console.log(`${lines.length} requests written down`)
