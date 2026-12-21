import { describe, it, expect } from 'vitest'
import { can, options, states } from '../../gogoscrum-web-client/src/delivery/rules.js'
describe('项目协作权限', () => {
  it('成员可跨岗位协作，历史职责不影响权限', () => {
    for (const role of ['OWNER', 'MANAGER', 'DEVELOPER']) {
      expect(can({ enabled: true, role })).toBe(true)
      expect(can({ enabled: 1, role, duties: 'QA' })).toBe(true)
    }
  })
  it('访客、停用账号和非成员不能编辑', () => {
    for (const m of [null, { role: 'MANAGER', enabled: 0 }, { role: 'GUEST', enabled: 1, duties: 'QA' }, { role: 'OWNER', enabled: 0 }, { enabled: 1 }])
      expect(can(m)).toBe(false)
  })
  it('保留完整的长 ID', () => {
    expect(options('1000000000000000001,1000000000000000002')).toEqual(['1000000000000000001', '1000000000000000002'])
    expect(options(null)).toEqual([])
  })
  it('版本状态包括回退', () => {
    expect(Object.values(states)).toEqual(['计划中', '可发布', '已上线', '已回退'])
  })
})
