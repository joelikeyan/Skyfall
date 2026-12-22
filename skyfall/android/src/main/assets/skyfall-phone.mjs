// Skyfall phone runner. Start in a dedicated, trusted Node.js 20+ terminal on the phone.
// The terminal owns the provider login. Android owns the screen, validation and input.
import { createServer } from 'node:http'
import { createDecipheriv, createCipheriv, randomBytes } from 'node:crypto'
import { spawn } from 'node:child_process'
import { accessSync, constants, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, isAbsolute } from 'node:path'
import { fileURLToPath } from 'node:url'

const providers = new Set(['codex', 'opencode', 'agy', 'grok'])
function executable(name) {
  if (!providers.has(name)) return
  for (const dir of process.env.PATH.split(':').filter(isAbsolute)) {
    const path = join(dir, name)
    try { accessSync(path, constants.X_OK); return path } catch {}
  }
}

// Use final assistant text only. Never interpret a tool event or echoed user message as a plan.
export function extract(cli, stdout) {
  let last = ''
  for (const line of stdout.split('\n')) {
    if (!line.trim()) continue
    let item
    try { item = JSON.parse(line) } catch { continue }
    if (cli === 'codex' && item.type === 'item.completed' && item.item?.type === 'agent_message')
      last = item.item.text
    if (cli === 'opencode' && item.type === 'text' && item.part?.type === 'text')
      last = item.part.text
    if (cli === 'agy' && item.event === 'result' && item.result?.status === 'SUCCESS')
      last = item.result.response
    if (cli === 'grok' && item.type === 'result' && !item.is_error && item.subtype === 'success')
      last = item.result
  }
  if (typeof last !== 'string' || !last.trim() || last.length > 12000) throw Error('reply')
  return last.trim().replace(/^```(?:json)?\s*([\s\S]*?)\s*```$/i, '$1')
}

function invocation(cli, prompt) {
  switch (cli) {
    case 'codex':
      return ['exec','--sandbox','read-only','--disable','shell_tool','--disable','unified_exec',
        '--ignore-user-config','--ephemeral','--skip-git-repo-check','--json','-']
    case 'opencode': return ['run','--format','json','--',prompt]
    case 'agy': return ['-p',prompt,'--output-format','stream-json']
    case 'grok': return ['-p',prompt,'--output-format','streaming-messages-json',
      '--tools','read_file','--disable-web-search','--no-plan','--no-subagents']
    default: throw Error('missing')
  }
}

function run(path, cli, prompt, response) {
  const cwd = mkdtempSync(join(tmpdir(),'skyfall-'))
  return new Promise((resolve) => {
    const env = { ...process.env }
    if (cli === 'opencode') env.OPENCODE_CONFIG_CONTENT = JSON.stringify({permission:{'*':'deny'}})
    const child = spawn(path,invocation(cli,prompt),{
      cwd, env, shell:false, stdio:['pipe','pipe','ignore'], detached:true,
    })
    let output = '', failure
    const terminate = (why) => {
      failure = why
      if (child.pid) {
        try { process.kill(-child.pid, 'SIGKILL') } catch { child.kill('SIGKILL') }
      }
    }
    const timer = setTimeout(()=>terminate('timeout'),110000)
    const disconnect = ()=>terminate('cancelled')
    response.once('close',disconnect)
    child.stdin.on('error',()=>{})
    child.stdin.end(cli === 'codex' ? prompt : undefined)
    child.stdout.setEncoding('utf8')
    child.stdout.on('data',chunk=>{
      if (output.length+chunk.length > 2_000_000) terminate('oversize')
      else output+=chunk
    })
    child.on('error',()=>{ failure='launch' })
    child.once('close',code=>{
      clearTimeout(timer)
      response.off('close',disconnect)
      rmSync(cwd,{recursive:true,force:true})
      if (failure || code !== 0) return resolve({error:failure || 'agent'})
      try { resolve({result:extract(cli,output)}) }
      catch { resolve({error:'reply'}) }
    })
  })
}

export function phoneServer(key) {
  const seen = new Map()
  let busy=false
  return createServer({requestTimeout:10000,headersTimeout:5000},async(req,res)=>{
    try {
      if (req.method !== 'POST' || req.url !== '/v1/plan' ||
          req.headers['content-type'] !== 'application/octet-stream') throw Error()
      const chunks=[]
      let total=0
      for await (const b of req) {
        if ((total+=b.length)>160000) throw Error()
        chunks.push(b)
      }
      const body=Buffer.concat(chunks)
      const nonce=body.subarray(0,12)
      const dec=createDecipheriv('aes-256-gcm',key,nonce)
      dec.setAAD(Buffer.from('skyfall-request-v1'))
      dec.setAuthTag(body.subarray(-16))
      const plain=Buffer.concat([dec.update(body.subarray(12,-16)),dec.final()])
      const {cli,prompt,time}=JSON.parse(plain.toString())
      const now=Date.now()
      for(const [id,until] of seen) if(now>until)seen.delete(id)
      const id=nonce.toString('hex')
      if(!Number.isSafeInteger(time)||Math.abs(now-time)>30000||seen.has(id)||!providers.has(cli))throw Error()
      seen.set(id,time+30000)
      const path=executable(cli)
      let result
      if(!path) result={error:'missing'}
      else if(prompt==null) result={result:'ready:'+cli}
      else if(busy) result={error:'busy'}
      else {
        if(typeof prompt!=='string'||prompt.length>60000)throw Error()
        busy=true
        try { result=await run(path,cli,prompt,res) }
        finally { busy=false }
      }
      const iv=randomBytes(12)
      const enc=createCipheriv('aes-256-gcm',key,iv)
      enc.setAAD(Buffer.concat([Buffer.from('skyfall-response-v1'),nonce]))
      const out=Buffer.concat([iv,enc.update(JSON.stringify(result)),enc.final(),enc.getAuthTag()])
      res.writeHead(200,{'Content-Type':'application/octet-stream','Cache-Control':'no-store'})
      res.end(out)
    }catch{
      res.writeHead(403)
      res.end()
    }
  })
}

if(process.argv[1] === fileURLToPath(import.meta.url)) {
  const key=randomBytes(32)
  const server=phoneServer(key)
  server.maxConnections=8
  server.on('error',()=>{console.error('Cannot open Skyfall port 31947. Check for another runner.');process.exitCode=1})
  server.listen(31947,'127.0.0.1',()=>{
    console.log('Skyfall · listening on this phone only')
    console.log('Found CLIs:', [...providers].filter(executable).join(', ') || 'none')
    console.log('Private pairing key for Skyfall Settings (changes on restart)')
    console.log(key.toString('base64url'))
    console.log('Keep this terminal running. Press Ctrl+C to end pairing.')
  })
}
