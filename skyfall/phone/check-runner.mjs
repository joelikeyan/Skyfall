// End-to-end test server. Only generated fixtures can be executed, never an installed CLI.
import { phoneServer } from '../android/src/main/assets/skyfall-phone.mjs'
import { randomBytes } from 'node:crypto'
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

const dir = mkdtempSync(join(tmpdir(), 'skyfall-fixture-'))
const plan = JSON.stringify({ answer: 'Find it', action: 'tap', id: 1, value: '', impact: 'routine' })
const events = {
  codex: { type: 'item.completed', item: { type: 'agent_message', text: plan } },
  agy: { event: 'result', result: { status: 'SUCCESS', response: plan } },
  opencode: { type: 'text', part: { type: 'text', text: plan } },
  grok: { type: 'result', subtype: 'success', result: plan }
}
for (const [cli, event] of Object.entries(events)) {
  const source = [
    '#!' + process.execPath,
    "const prompt = process.argv.includes('exec') ? require('fs').readFileSync(0,'utf8') : process.argv.find(a=>a.includes('Android planner'))",
    "if (!prompt?.includes('1. Search [tap]')) process.exit(2)",
    "console.log(" + JSON.stringify(JSON.stringify(event)) + ")",
  ].join('\n')
  writeFileSync(join(dir, cli), source, { mode: 0o700 })
}
process.env.PATH = dir
const key = randomBytes(32)
const server = phoneServer(key)
server.listen(0, '127.0.0.1', () => console.log(server.address().port, key.toString('base64url')))
process.stdin.on('end', () => {
  server.close()
  rmSync(dir, { recursive: true, force: true })
})
process.stdin.resume()
