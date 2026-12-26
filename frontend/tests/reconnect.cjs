const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const ts = require('typescript')

const source = fs.readFileSync(path.resolve(__dirname, '../src/api/reconnect.ts'), 'utf8')
const code = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } }).outputText

function setup(responses, visibilityState = 'visible') {
  const calls = []
  const document = Object.assign(new EventTarget(), { visibilityState })
  const exports = {}
  vm.runInNewContext(code, {
    exports, document, TypeError, Uint8Array, crypto: globalThis.crypto,
    setTimeout: (callback) => setImmediate(callback),
    fetch: async (input, init) => {
      calls.push({ input, init })
      const response = responses[calls.length - 1]
      if (response instanceof Error) throw response
      return response
    },
  })
  return { ...exports, calls, document }
}
const settle = () => new Promise((resolve) => setTimeout(resolve, 20))

test('a dropped request is resent unchanged only after the page is visible again', async () => {
  const { fetchWithReconnect, calls, document } = setup([new TypeError('Load failed'), 'ok'], 'hidden')
  const init = { method: 'POST', body: '{"submissionId":"a"}' }
  const pending = fetchWithReconnect('/attempts', init)
  await settle()
  assert.equal(calls.length, 1)
  document.visibilityState = 'visible'
  document.dispatchEvent(new Event('visibilitychange'))
  assert.equal(await pending, 'ok')
  assert.deepEqual(calls, [{ input: '/attempts', init }, { input: '/attempts', init }])
})

test('resending stops after two retries and ignores non-network errors', async () => {
  const offline = setup([1, 2, 3, 4].map(() => new TypeError('Failed to fetch')))
  await assert.rejects(offline.fetchWithReconnect('/attempts', {}), TypeError)
  assert.equal(offline.calls.length, 3)
  const aborted = setup([new Error('aborted'), 'ok'])
  await assert.rejects(aborted.fetchWithReconnect('/attempts', {}), /aborted/)
  assert.equal(aborted.calls.length, 1)
})

test('submission ids are unique and fit the backend limit', () => {
  const { createSubmissionId } = setup([])
  assert.match(createSubmissionId(), /^[0-9a-f]{32}$/)
  assert.notEqual(createSubmissionId(), createSubmissionId())
})
