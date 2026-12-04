import { describe, expect, it } from 'vitest'
import { idempotencyKey, resolveBlobResponse, resolveEnvelope } from './client'

describe('resolveEnvelope', () => {
  it('code=0 时返回 data', () => {
    expect(resolveEnvelope({ code: 0, message: 'success', data: { a: 1 } })).toEqual({ a: 1 })
    expect(resolveEnvelope({ code: 0, message: 'success', data: null })).toBeNull()
  })

  it('业务码抛出带 code/data 的错误（1002 conflicts[]）', () => {
    try {
      resolveEnvelope({
        code: 1002,
        message: '手机号互斥冲突',
        data: { conflicts: [{ phone: '13800000001', roles: [{ role: '维保人员', owner: '张伟' }] }] }
      })
      expect.unreachable('应抛出异常')
    } catch (e) {
      expect(e.code).toBe(1002)
      expect(e.data.conflicts).toHaveLength(1)
      expect(e.data.conflicts[0].roles[0].role).toBe('维保人员')
    }
  })

  it('401 标记为登录过期错误', () => {
    try {
      resolveEnvelope({ code: 401, message: '登录已过期' })
      expect.unreachable('应抛出异常')
    } catch (e) {
      expect(e.code).toBe(401)
    }
  })

  it('非信封响应（如 PDF blob）原样返回', () => {
    const raw = { some: 'raw' }
    expect(resolveEnvelope(raw)).toBe(raw)
  })
})

describe('resolveBlobResponse', () => {
  it('JSON 内容类型的 401 envelope 抛错，避免错误 JSON 被当文件落盘', async () => {
    const blob = new Blob(['{"code":401,"message":"会话已在其他设备登录，请重新登录","data":null}'], { type: 'application/json' })
    try {
      await resolveBlobResponse(blob, 'application/json')
      expect.unreachable('应抛出异常')
    } catch (e) {
      expect(e.code).toBe(401)
      expect(e.message).toContain('重新登录')
    }
  })

  it('JSON 内容类型的业务错误 envelope 抛出业务错误', async () => {
    const blob = new Blob(['{"code":422,"message":"合同未生效，无法生成收费计划","data":null}'], { type: 'application/json' })
    await expect(resolveBlobResponse(blob, 'application/json;charset=UTF-8')).rejects.toMatchObject({ code: 422 })
  })

  it('JSON 内容类型但非 envelope 或 code=0 时原样返回 blob', async () => {
    const raw = new Blob(['{"unexpected":true}'], { type: 'application/json' })
    await expect(resolveBlobResponse(raw, 'application/json')).resolves.toBe(raw)
    const ok = new Blob(['{"code":0,"message":"success","data":null}'], { type: 'application/json' })
    await expect(resolveBlobResponse(ok, 'application/json')).resolves.toBe(ok)
  })

  it('二进制内容类型不做解析，原样返回 blob', async () => {
    const bin = new Blob(['PK\x03\x04fake'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' })
    await expect(resolveBlobResponse(bin, 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet')).resolves.toBe(bin)
  })
})

describe('idempotencyKey', () => {
  it('多次生成互不相同', () => {
    const keys = new Set(Array.from({ length: 50 }, () => idempotencyKey()))
    expect(keys.size).toBe(50)
  })
})
