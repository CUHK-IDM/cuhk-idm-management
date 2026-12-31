import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, changed, directFinish } from './core'

// 完成使用卡片的版本号。遇到并发更新只刷新，不代替用户重复提交。
export function useFinishGeneral(refresh) {
  const finishing = ref(new Set())
  async function finish(t) {
    if (!directFinish(t) || finishing.value.has(t.id)) return
    if (t.blocked) return ElMessage.warning('请先在任务详情里解除阻塞')
    finishing.value.add(t.id)
    try {
      await api.post('/tasks/' + t.id + '/finish', { revision: t.revision })
      ElMessage.success('已完成「' + t.name + '」')
      changed()
    } catch {
      await refresh()
    } finally {
      finishing.value.delete(t.id)
    }
  }
  return { finish, finishing }
}
