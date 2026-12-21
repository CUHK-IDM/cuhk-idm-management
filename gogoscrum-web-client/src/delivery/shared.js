import { ref, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import store from '@/modules/store'
import { get, put, post, del } from '@/api/http'
export { names, states, fmt, options, can } from './rules'
export const user = () => store.get('user')?.id
export const projectPath = (p) => '/api/projects/' + p
export { get, put, post, del }
export function useTeam() {
  const p = useRoute().params.projectId
  const actions = ref({})
  const members = ref([]),
    teams = ref([]),
    categories = ref([])
  const me = computed(() => members.value.find((m) => m.user_id == user()))
  const member = (id) => members.value.find((m) => m.user_id == id)?.nickname || '未分配'
  const team = (id) => teams.value.find((m) => m.id == id)?.name || '未分组'
  const refresh = async () => {
    let { data } = await get(projectPath(p) + '/teams')
    actions.value = data.actions || {}
    members.value = data.members
    teams.value = data.teams
    categories.value = data.categories
  }
  onMounted(refresh)
  return { p, actions, teams, members, member, team, categories, me, refresh }
}
