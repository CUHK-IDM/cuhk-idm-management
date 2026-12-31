import { expect, it } from 'vitest'
import { projectPrompts } from '../../gogoscrum-web-client/src/v3/projectPrompts.js'
import { aiText } from '../../gogoscrum-web-client/src/v3/resources.js'

it('所有项目使用自动上线，按仓库选择正式站核验方式', () => {
  const id='1586747835737526272'
  for (const repo of ['', 'CUHK-IDM/missgel-workspace']) {
    const {production,local,test}=projectPrompts(repo,'MGL',id)
    expect(test).toBeUndefined()
    for(const part of ['自动构建和自动发布','X-MissGel-Revision','https://dashboard.missgel.net/','401'])
      expect(production).toContain(part)
    expect(production).not.toMatch(/startup:read|MissGEL\.env|--admin|staging/)
    expect(local).toContain('/projects/'+id+'/resources')
    expect(aiText({promptBody:'核对岗位'},'MGL-T3','验收','',true)).toContain('[MGL-T3]')
    expect(aiText({promptBody:'核对岗位'},'MGL-T3','验收','',true)).toContain('核对岗位')
  }
  expect(projectPrompts('org/other','MGL',id).production).not.toContain('dashboard.missgel.net')
  expect(projectPrompts('cuhk-idm/missgel-workspace','MGL','234').production).toContain('dashboard.missgel.net')
  expect(projectPrompts('','NEW','234').production).toContain('自动构建和自动发布')
})
it('keeps member startup usable without developer tokens', () => {
  for (const enabled of [true,false]) {
    const {local}=projectPrompts('','MGL','123',enabled)
    for(const part of ['05 部署运维','下载百炼配置','--file','--check','禁止覆盖','/api/knowledge/status']) expect(local).toContain(part)
    expect(local.includes('startup:read')).toBe(enabled)
    expect(local.includes('/api/developer/v1/projects/123/startup/bailian')).toBe(enabled)
  }
})
it('targets the main production build and checks the deployed version',()=>{
  const {local,production}=projectPrompts('CUHK-IDM/cuhk-idm-management','MG','456')
  expect(local).not.toMatch(/百炼|startup:read/)
  for(const part of ['自动构建和自动发布','main','未触发部署','/api/health']) expect(production).toContain(part)
  expect(production).not.toMatch(/staging|在线测试|测试部署|审批|人工发起/)
  expect(aiText({},'MG-T3')).not.toMatch(/进展接口|禁止代审/)
})
