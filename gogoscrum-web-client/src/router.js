import { createRouter, createWebHistory } from 'vue-router'
import store from '@/modules/store'
import PublicLayout from '@/components/layout/PublicLayout.vue'
import Login from '@/views/Login.vue'

const toProject = (name, query) => (to) => ({ name, params: { projectId: to.params.projectId }, query: query ? query(to) : undefined })

const routes = [
  {
    path: '/layout',
    name: 'Layout',
    component: () => import('@/components/layout/BaseLayout.vue'),
    redirect: { name: 'MyProjects' },
    children: [
      {
        path: '/meeting-import',
        name: 'MeetingImport',
        component: () => import('@/v3/MeetingImport.vue')
      },
      {
        path: '/projects',
        name: 'MyProjects',
        component: () => import('@/views/ProjectList.vue')
      },
      {
        path: '/projects/:projectId',
        component: () => import('@/components/layout/ProjectLayout.vue'),
        children: [
          // V3：进入项目按角色跳到首页（项目经理、产品经理到总览，其他正式成员到我的任务，访客到看板）
          { path: '', name: 'ProjectLayout', component: () => import('@/v3/Home.vue') },
          { path: 'overview', name: 'Overview', component: () => import('@/v3/Overview.vue') },
          { path: 'github', name: 'GitHubInbox', redirect: to => ({ name: 'Outputs', params: to.params, query: { view: 'claims' } }) },
          { path: 'my', name: 'MyWork', component: () => import('@/v3/MyWork.vue') },
          { path: 'board', name: 'TaskBoard', component: () => import('@/v3/Board.vue') },
          { path: 'discussions/:topicId?', name: 'Discussions', component: () => import('@/v3/Discussions.vue') },
          { path: 'outputs', name: 'Outputs', redirect: to => ({ name: 'MyWork', params: to.params, query: to.query.task ? { task: to.query.task } : {} }) },
          { path: 'cases', name: 'ProjectCases', component: () => import('@/v3/ProjectCases.vue') },
          { path: 'tasks', name: 'Tasks', component: () => import('@/v3/TaskList.vue') },
          { path: 'requirements', name: 'Requirements', component: () => import('@/v3/ReqList.vue') },
          { path: 'requirements/:reqId', name: 'RequirementDetail', component: () => import('@/v3/ReqDetail.vue') },
          { path: 'sprints', name: 'SprintList', component: () => import('@/v3/Iterations.vue') },
          { path: 'releases', name: 'DeliveryReleases', redirect: toProject('SprintList') },
          { path: 'resources', name: 'ProjectResources', component: () => import('@/v3/Resources.vue') },
          { path: 'knowledge', name: 'Knowledge', component: () => import('@/delivery/Knowledge.vue') },
          { path: 'doc/:docId', name: 'DocDetails', component: () => import('@/views/DocDetails.vue') },
          { path: 'details', name: 'ProjectDetails', component: () => import('@/views/ProjectDetails.vue') },
          { path: 'teams', name: 'DeliveryTeams', component: () => import('@/v3/Teams.vue') },
          { path: 'tags', name: 'Tags', component: () => import('@/views/TagList.vue') },
          { path: 'invitations', name: 'InvitationList', component: () => import('@/views/InvitationList.vue') },

          // 旧地址保留为跳转，避免收藏夹、通知和旧邮件中的链接失效
          { path: 'boards', name: 'BoardWithoutSprint', redirect: toProject('TaskBoard') },
          { path: 'boards/:sprintId', name: 'Board', redirect: toProject('TaskBoard', (to) => ({ sprint: to.params.sprintId })) },
          { path: 'issues', name: 'IssueList', redirect: toProject('Tasks') },
          { path: 'workbench', name: 'Workbench', redirect: toProject('MyWork') },
          { path: 'work/:mode', name: 'DeliveryWork', redirect: toProject('MyWork') },
          { path: 'test/:rest(.*)*', name: 'TestRetired', redirect: toProject('ProjectCases') },
          { path: 'backlog', name: 'Backlog', redirect: toProject('ProjectLayout') },
          { path: 'metrics', name: 'DeliveryMetrics', redirect: toProject('Overview') },
          { path: 'workflow', name: 'DeliveryWorkflow', redirect: toProject('TaskBoard') },
          { path: 'components', name: 'Components', redirect: toProject('TaskBoard') },
          { path: 'charts/:rest(.*)*', name: 'Charts', redirect: toProject('Overview') },
          {
            path: 'releases/:mode(plan|live|back)',
            redirect: toProject('DeliveryReleases', (to) => ({ state: { live: 'PUBLISHED', back: 'ROLLED_BACK', plan: 'PLANNED' }[to.params.mode] }))
          },
          { path: 'files', name: 'FileList', redirect: toProject('Knowledge') },
          { path: 'files/:folderId', name: 'Folder', redirect: toProject('Knowledge', (to) => ({ folder: to.params.folderId })) },
          { path: 'docs', name: 'DocList', redirect: toProject('Knowledge', (to) => to.query) }
        ]
      }
    ]
  },
  {
    path: '/public',
    name: 'PublicLayout',
    component: PublicLayout,
    children: [
      {
        path: '/',
        name: 'Homepage',
        component: () => import('@/views/Index.vue')
      },
      {
        path: '/opensource',
        name: 'OpenSource',
        component: () => import('@/views/OpenSource.vue')
      },
      {
        path: '/login',
        name: 'Login',
        component: Login
      },
      {
        path: '/login/callback/:provider',
        name: 'OauthLoginCallback',
        component: () => import('@/views/OauthLoginCallback.vue')
      },
      {
        path: '/logout',
        name: 'Logout',
        component: () => import('@/views/Logout.vue')
      },
      {
        path: '/register',
        name: 'Register',
        component: () => import('@/views/Register.vue')
      },
      {
        path: 'docs/:docId',
        name: 'DocView',
        component: () => import('@/views/DocView.vue')
      },
      {
        path: '/invitations/:invitationCode',
        name: 'InvitationRedirect',
        component: () => import('@/views/InvitationRedirect.vue')
      }
    ]
  }
]
const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes
})

router.beforeEach((to, from, next) => {
  if (to.name === 'Tasks' && ['cases', 'outputs'].includes(to.query.view)) {
    const query = { ...to.query }
    delete query.view
    return next({ name: to.query.view === 'cases' ? 'ProjectCases' : 'Outputs', params: to.params, query, hash: to.hash, replace: true })
  }
  let user = store.get('user')
  const publicRoutes = ['Homepage', 'OpenSource', 'Login', 'OauthLoginCallback', 'Register', 'DocView']
  if (!publicRoutes.includes(to.name) && !user) {
    localStorage.setItem('lastUrl', to.fullPath)
    console.warn('Requested url rejected: ' + to.fullPath)
    next({ name: 'Login' })
    return
  }

  next()
})

export default router
