'use strict'
/** e2e 直连数据库：仅用于测试前置（时间回拨、状态复位、按真实数据解析测试 ID）。 */

const fs = require('fs')
const path = require('path')
const { execFileSync } = require('child_process')

function dbExec(sql) {
  const root = path.resolve(__dirname, '../..')
  let pass = process.env.DB_PASSWORD || ''
  if (!pass) {
    try {
      const env = fs.readFileSync(path.join(root, '.env'), 'utf8')
      const m = env.match(/^DB_PASSWORD=(.*)$/m)
      if (m) pass = m[1].trim()
    } catch (e) {
      /* 无 .env 时留空 */
    }
  }
  const args = ['--default-character-set=utf8mb4', '-h127.0.0.1', '-P3306', '-umaintenance_app', 'maintenance', '-N', '-e', sql]
  return execFileSync('mysql', args, {
    env: { ...process.env, MYSQL_PWD: pass },
    encoding: 'utf8',
    stdio: ['ignore', 'pipe', 'pipe']
  }).trim()
}

module.exports = { dbExec }
