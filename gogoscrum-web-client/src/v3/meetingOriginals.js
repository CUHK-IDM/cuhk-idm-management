import { post } from '@/api/http'

export const originalTypes = '.pdf,.doc,.docx,.pptx,.xlsx,.png,.jpg,.jpeg,.txt,.md'
export function validateOriginals(files) {
  if (files.length > 20 || files.reduce((total,f) => total + f.size,0) > 45*1024*1024)
    return '每场最多 20 个文件，合计不超过 45 MB。'
  const bad = files.find(f => !f.size || f.name.length > 128 || !originalTypes.split(',').some(ext => f.name.toLowerCase().endsWith(ext)))
  return bad ? '请检查文件大小、名称或格式：' + bad.name : ''
}

export function meetingForm(files, event) {
  const form = new FormData()
  if (event) form.append('event',JSON.stringify(event))
  for (const file of files) form.append('files',file,file.name)
  return form
}

export async function supplement(project, eventId, files) {
  const { data } = await post('/api/meeting-import/projects/'+project+'/events/'+eventId+'/originals',meetingForm(files))
  if (data.projectId !== project || data.eventId !== eventId || !data.folderId || data.added+data.skipped !== files.length)
    throw Error('归档结果待核对，请在会议详情中查看。')
  return data
}
