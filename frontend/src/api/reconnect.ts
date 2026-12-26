const MAX_RESEND_COUNT = 2
const RESEND_DELAY_MS = 1000
const SUBMISSION_ID_BYTES = 16

// 手机切到后台时系统会断开连接，fetch 以 TypeError 失败；回到前台后自动重发。
// 请求可能已被服务端处理，只能用于带幂等标识的请求。
export async function fetchWithReconnect(input: string, init: RequestInit): Promise<Response> {
  for (let resendCount = 0; ; resendCount++) {
    try {
      return await fetch(input, init)
    } catch (error: unknown) {
      if (!(error instanceof TypeError) || resendCount >= MAX_RESEND_COUNT) throw error
      await waitUntilVisible()
      await new Promise((resolve) => setTimeout(resolve, RESEND_DELAY_MS))
    }
  }
}

// crypto.randomUUID 只在 HTTPS 或 localhost 可用，局域网调试时不存在。
export function createSubmissionId() {
  return Array.from(crypto.getRandomValues(new Uint8Array(SUBMISSION_ID_BYTES)), (byte) => byte.toString(16).padStart(2, '0')).join('')
}

function waitUntilVisible(): Promise<void> {
  if (document.visibilityState === 'visible') return Promise.resolve()
  return new Promise((resolve) => {
    function handleVisibilityChange() {
      if (document.visibilityState !== 'visible') return
      document.removeEventListener('visibilitychange', handleVisibilityChange)
      resolve()
    }
    document.addEventListener('visibilitychange', handleVisibilityChange)
  })
}
