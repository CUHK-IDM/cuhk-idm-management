import { ref, provide, watch } from 'vue'
import { useRoute } from 'vue-router'
import { api } from './core'
import { githubKind } from './outputs'

export const githubContext = Symbol('githubCommits')

// The drawer and the summary each make one batch request, shared by all their output lists.
export function provideCommits(rows, task) {
  const route = useRoute()
  const commits = ref({})
  provide(githubContext, commits)
  watch(
    [rows, () => route.params.projectId],
    ([items, project], _, cleanup) => {
      let active = true,
        timer
      cleanup(() => {
        active = false
        clearTimeout(timer)
      })
      const ids = items?.filter((o) => githubKind(o.url) === 'COMMIT').map((o) => o.id) || []
      commits.value = {}
      if (!ids.length) return
      const path = '/projects/' + project + '/github/commits'
      const params = task ? { task: task.value } : {}
      async function refresh() {
        let delay = 120000
        try {
          const data = await api.get(path, params)
          if (!active) return
          commits.value = Object.fromEntries(ids.map((id) => [id, data[id] || { state: 'UNBOUND' }]))
          for (const entry of Object.values(data)) {
            if (entry.state === 'PENDING') delay = Math.min(delay, 3500)
            else if (entry.retry) delay = Math.min(delay, Math.max(3, Number(entry.retryAfter) || 30) * 1000 + 750)
          }
        } catch {
          if (!active) return
          // The gateway can fail before the API returns any per-commit states.
          commits.value = Object.fromEntries(ids.map((id) => [id, { state: 'UNAVAILABLE', retry: true }]))
          delay = 30000
        }
        if (active) timer = setTimeout(refresh, delay)
      }
      refresh()
    },
    { immediate: true }
  )
  return commits
}
