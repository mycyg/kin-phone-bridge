/*
 * Lets the web say every sentence of web-sentences.json again, so that SameWordsTest holds the phone to what the web says now.
 * Run it after a change to the web's lg/words:
 *
 *   node android/app/src/test/same-words/refresh.mjs [folder of the web app]
 *
 * To add a case, write its data and the function's name into the table, with null for the sentence, and run this.
 */
import { readFileSync, writeFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const web = process.argv[2] ? pathToFileURL(resolve(process.argv[2]) + '/') : new URL('../../../../../web/', import.meta.url)
const { build } = createRequire(new URL('package.json', web))('esbuild')
const stubReact = { name: 'stub-react', setup(b) {
  b.onResolve({ filter: /^react(-dom)?$/ }, () => ({ path: 'react', namespace: 'stub' }))
  b.onLoad({ filter: /.*/, namespace: 'stub' }, () => ({ contents: 'export const useCallback=()=>{}, useEffect=()=>{}, useRef=()=>({}), useState=()=>[]; export default {}' }))
} }
async function load(path) {
  const bundle = await build({ entryPoints: [fileURLToPath(new URL(path, web))], bundle: true, write: false, format: 'esm', platform: 'node', plugins: [stubReact] })
  return import('data:text/javascript;base64,' + Buffer.from(bundle.outputFiles[0].contents).toString('base64'))
}
const w = await load('src/client/lg/words.ts'), { mayRepeat } = await load('src/client/lg/views/studio/room/asks.ts')

/** The moment and the place in which the table speaks; Fixtures.kt has the same. */
const now = Date.parse('2026-12-30T03:31:46Z'), today = '2026-12-30', zone = { tz: 'Asia/Shanghai' }

const groups = { ask: 'NEEDS_YOU', doing: 'UNDER_WAY', done: 'DONE', away: 'AWAY' }
const tones = { warn: 'WARM', bad: 'BAD', live: 'LIVE', ok: 'DONE', off: 'STILL' }
const percent = (part) => part === null ? null : `${Math.round(part * 100)}%`
const inOneLine = (rows, line) => rows.map(line).join('；')
const light = (minutes) => minutes === null ? null : { daylightMinutes: minutes }
const asked = (work) => [...work.waiting ?? [], ...work.asks ?? []].find(({ kind }) => kind !== 'question')
const ask = ({ work }) => w.askSays(asked(work), work)
const isRepeatable = ({ work }) => [asked(work)].map((one) => ({ ...one, kind: 'approval' })).every((one) => one.canAlwaysAllow && mayRepeat(work, one, one))
const ring = ({ cycle }) => w.cycleRing(cycle, today, zone)
const codes = () => [...new Set(Object.values(w.WORDS).flatMap(Object.keys))].filter((code) => /^[a-z][a-z_-]+$/.test(code)).sort().join(' ')

/** How each function is asked. A name of its own stands for the same function asked in another way. */
const says = {
  sayWhen: ({ at }) => w.sayWhen(at, now, zone),
  rainAndWind: ({ hour }) => w.rainAndWind(hour),
  ownerBasis: ({ owner }) => w.ownerBasis(owner, now, zone),
  sayAgo: ({ at }) => w.sayAgo(at, now, zone),
  sayIn: ({ at }) => w.sayIn(at, now, zone),
  sayWhenDay: ({ day }) => w.sayWhen(day, now, zone),
  sayAgoDay: ({ day }) => w.sayAgo(day, now, zone),
  sayInDay: ({ day }) => w.sayIn(day, now, zone),
  sayDay: ({ day }) => w.sayDay(day, now, zone),
  sayPage: ({ day }) => w.sayPage(day, now, zone),
  sayDate: ({ day }) => w.sayDate(day, zone),
  sayWeekday: ({ day }) => w.sayWeekday(day, zone),
  saySpan: ({ ms }) => w.saySpan(ms),
  sayShift: ({ ms }) => w.sayShift(ms),
  countdown: ({ ms }) => Object.values(w.countdown(ms)).join('|'),
  sayHour: ({ hour }) => w.sayHour(hour),
  sayClock: ({ clock }) => w.sayTime(clock),
  sayRange: ({ from, until }) => w.sayRange(from, until, now, zone),
  sayRangeDays: ({ from, until }) => w.sayRange(from, until, now, zone),

  human: ({ text }) => w.human(text, now, zone),
  plainly: ({ text }) => w.plainly(text, now, zone),
  asWritten: ({ text }) => w.asWritten(text, now, zone),
  progressSays: ({ text }) => w.progressSays(text),
  codes,
  sayError: ({ error, status, doing }) => w.sayError({ error, status }, doing),
  testSays: ({ result }) => w.testSays(result),

  helperName: ({ id }) => w.helperName(id),
  helperLetter: ({ id }) => w.helperLetter(id),
  inARow: ({ names }) => w.inARow(names),
  howMany: ({ n }) => w.howMany(n, '件事'),
  beside: ({ pieces }) => w.beside(...pieces),
  fileWord: ({ name }) => w.fileWord(name),
  thisFile: ({ name }) => w.thisFile(name),
  folderWord: ({ path }) => w.folderWord(path),
  modelWord: ({ id }) => w.modelWord(id),
  paceWord: ({ ms }) => w.paceWord(ms),

  moodLine: ({ dimensions }) => w.moodLine(dimensions),
  strongest: ({ dimensions }) => w.strongest(dimensions).map(({ word, value, usual }) => `${word} ${value}/${usual ?? ''}`).join('，'),
  dimWord: ({ key }) => w.dimWord(key),
  beatSays: ({ lane, beat }) => w.beatSays(lane, beat, now, zone),
  mindLines: ({ home }) => inOneLine(w.mindLines(home, now, zone), ({ what, when }) => `${what} ${when}`),
  nowSays: ({ home, health }) => w.nowSays(home, health),
  ownerLine: ({ state }) => w.ownerLine(state),
  ownerAxes: ({ state }) => inOneLine(w.ownerAxes(state), ({ word, value, band, why }) => `${word} ${value ?? ''} ${band} ${why}`),

  saySky: ({ sky }) => w.saySky(sky),
  sayPlace: ({ ambient }) => w.sayPlace(ambient),
  sayDaylight: (given) => w.sayDaylight(light(given.light), light(given.before)),
  sayDaylightThan: (given) => w.sayDaylight(light(given.light), light(given.before), '前一天'),
  sayMoon: ({ slug, rise, set, visible }) => w.sayMoon({ moon: { phaseName: slug }, moonriseHm: rise, moonsetHm: set, moonVisibleTonight: visible }),
  sayWarning: ({ warning }) => w.sayWarning(warning, now, zone).text,
  warningUntil: ({ warning }) => w.sayWarning(warning, now, zone).until,
  sayHeld: ({ held }) => w.sayHeld(held),
  sayNextRain: ({ hours }) => w.sayNextRain(hours, now, zone),
  hourSays: ({ story, hour, nowHour }) => w.hourSays(story, hour, nowHour),

  cycleName: ({ cycle }) => w.cycleName(cycle),
  cycleRing: (given) => {
    const { day, here, late, near, length, stays, expected } = ring(given)
    return [day ?? '', here, late, near, length, stays, expected?.join('-') ?? ''].join('|')
  },
  cycleUnder: (given) => ring(given).under,
  cycleSays: ({ cycle }) => w.cycleSays(cycle, today, zone),
  cycleAct: ({ cycle }) => w.cycleAct(cycle),
  cycleGuess: ({ cycle, day }) => w.cycleGuess(cycle, day, today, zone),
  cycleNews: ({ cycle, from }) => w.cycleNews(cycle, from, zone),
  cycleHabit: ({ cycle }) => w.cycleHabit(cycle),
  cycleTurns: ({ cycle }) => inOneLine(w.cycleTurns(cycle), ({ day, span }) => `${day} ${span}`),
  cycleLead: ({ cycle }) => w.cycleLead(cycle),

  itemName: ({ item, cycles }) => w.itemName(item, cycles, undefined, zone),
  itemNameToday: ({ item, cycles }) => w.itemName(item, cycles, now, zone),
  itemSays: ({ item, cycles }) => w.itemSays(item, cycles, now, zone),
  itemDiscreet: ({ item, cycles }) => w.itemDiscreet(item, cycles),
  ruleSays: ({ rule }) => w.ruleSays(rule),
  routineSays: ({ routine }) => w.routineSays(routine),
  letterSays: ({ letter }) => w.letterSays(letter, now, zone),
  wishName: ({ wish }) => w.wishName(wish),
  wishSays: ({ wish }) => w.wishSays(wish),
  planSays: ({ plan }) => w.planSays(plan, now, zone),
  outingSays: ({ outing }) => w.outingSays(outing),
  cadenceSays: ({ cadence }) => w.cadenceSays(cadence, now, zone),

  nightSays: ({ plan }) => w.nightSays(plan),
  archiveSays: ({ status }) => w.archiveSays(status, now, zone),
  reachSays: ({ contact }) => w.reachSays(contact, 'p', now),
  quietSays: ({ rules }) => w.quietSays(rules),
  deliverySays: ({ delivery }) => w.deliverySays(delivery, now, zone),
  suggestionSays: ({ suggestion }) => w.suggestionSays(suggestion),

  taskName: ({ work }) => w.taskName(work),
  taskSays: ({ work }) => w.taskSays(work),
  taskGroup: ({ work }) => groups[w.taskGroup(work)],
  taskTone: ({ work }) => tones[w.taskTone(work)],
  taskTime: ({ work }) => w.taskTime(work, now, zone),
  taskGist: ({ text }) => w.taskGist({ state: 'done', result: text }),
  taskGistOf: ({ work }) => w.taskGist(work),
  measureOf: ({ work }) => percent(w.measureOf(work)),
  gateSays: ({ work }) => w.gateSays(work),
  askWhat: (given) => ask(given).what,
  askThen: (given) => ask(given).then,
  askCommand: (given) => ask(given).command,
  askOpen: (given) => ask(given).open && 'open',
  askForTask: (given) => isRepeatable(given) && 'yes',
  askLetter: (given) => ask(given).letter,
  tierWord: ({ mode }) => w.tierWord(mode),
  leftWord: ({ quota }) => w.leftWord(quota, now, zone),
  leftLines: ({ quota }) => w.leftLines(quota, now, zone).join('；'),
  helperSays: ({ quota, mode }) => w.helperSays({ specialistId: 'gemini', mode }, quota, now, zone),
  helperSaysKin: ({ id }) => w.helperSays({ specialistId: id }, null, now, zone),
  stanceSays: ({ claim }) => w.stanceSays(claim),
  verdictSays: ({ approval }) => w.verdictSays(approval),
  pointSays: ({ label }) => w.pointSays({ label }),
  changeSays: ({ change }) => w.changeSays(change),
  goalSays: ({ goal }) => w.goalSays(goal),
  allowSays: ({ rule }) => w.allowSays(rule),
  toolWord: ({ name, args }) => w.toolWord(name, args),
  toolsSay: ({ calls }) => w.toolsSay(calls),
  toolDoes: ({ tool }) => w.toolDoes(tool),

  healthSays: ({ health }) => w.healthSays(health, now, zone),
  checkedSays: ({ checked }) => w.checkedSays(checked, now, zone),
  channelsSay: ({ channels }) => w.channelsSay(channels),
  heartSays: ({ state }) => w.heartSays(state),
  folderSays: ({ folder }) => w.folderSays(folder),
}

const file = new URL('../resources/web-sentences.json', import.meta.url)
let sentences = 0, changed = 0
const table = JSON.parse(readFileSync(file, 'utf8')).map((one) => ({
  given: one.given,
  says: Object.fromEntries(Object.entries(one.says).map(([what, before]) => {
    const sentence = says[what](one.given) || null
    sentences += 1
    if (sentence !== before) { changed += 1; console.log(`${what}: ${before} → ${sentence}`) }
    return [what, sentence]
  })),
}))
writeFileSync(file, `[\n${table.map((one) => JSON.stringify(one)).join(',\n')}\n]\n`)
console.log(`${sentences} sentences, ${changed} of them new or changed`)
