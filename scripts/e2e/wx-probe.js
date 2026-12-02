// 只读探测：不落地会话；走自建后端 wx.request（云托管已下架）
const automator = require('miniprogram-automator'); const path = require('path')
const sleep = ms => new Promise(r => setTimeout(r, ms))
;(async () => {
  const mp = await automator.connect({ wsEndpoint: 'ws://localhost:9421', timeout: 60000 }); await sleep(1500)
  await mp.evaluate((baseUrl) => {
    wx.__probe = null
    wx.login({
      success: (r) => {
        const code = r.code || ''
        if (!code) { wx.__probe = { step: 'wx.login', error: 'no code' }; return }
        wx.request({
          url: baseUrl.replace(/\/+$/, '') + '/auth/wx-login',
          method: 'POST',
          header: { 'Content-Type': 'application/json' },
          data: { code },
          success: (res) => {
            const b = res.data || {}
            const d = b.data || {}
            wx.__probe = {
              codeLen: code.length, status: res.statusCode, code: b.code, message: b.message,
              hasToken: !!d.token, role: d.role || null, home: d.home || null
            }
          },
          fail: (e) => { wx.__probe = { step: 'wx.request', error: e && e.errMsg } }
        })
      },
      fail: (e) => { wx.__probe = { step: 'wx.login', error: e && e.errMsg } }
    })
  }, 'https://www.boweidt.top')
  await sleep(6000)
  const out = await mp.evaluate(() => wx.__probe)
  console.log('PROBE ' + JSON.stringify(out))
  await mp.disconnect()
})().catch(e => { console.error('ERR', e.message); process.exit(1) })
