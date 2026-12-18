import { createRouter, createWebHistory } from 'vue-router'
import store from '@/modules/store'

const routes = [
  {
    path: '/layout',
    name: 'Layout',
    component: () => import('@/components/layout/BaseLayout.vue'),
    redirect: {
      name: 'Board'
    },
    children: [
      {
        path: '/projects',
        name: 'MyProjects',
        component: () => import('@/views/ProjectList.vue')
      },
      {
        path: '/projects/:projectId',
        name: 'ProjectLayout',
        component: () => import('@/components/layout/ProjectLayout.vue'),
        redirect: (to) => ({ name: 'BoardWithoutSprint', params: { projectId: to.params.projectId } }),
        children: [
          { path: 'boards', name: 'BoardWithoutSprint', component: () => import('@/views/Board.vue') },
          { path: 'boards/:sprintId', name: 'Board', component: () => import('@/views/Board.vue') },
          { path: 'requirements', name: 'Requirements', component: () => import('@/delivery/Requirements.vue') },
          { path: 'knowledge', name: 'Knowledge', component: () => import('@/delivery/Knowledge.vue') },
          { path: 'work/accept', component: () => import('@/delivery/Requirements.vue') },
          { path: 'work/requirements', redirect: { name: 'Requirements' } },
          { path: 'work/feedback', redirect: { name: 'Requirements', query: { source: '客户反馈' } } },
          { path: 'work/review', redirect: (to) => '/projects/' + to.params.projectId + '/work/mine' },
          {
            path: 'teams',
            name: 'DeliveryTeams',
            component: () => import('@/delivery/Teams.vue')
          },
          {
            path: 'work/:mode',
            name: 'DeliveryWork',
            component: () => import('@/delivery/Work.vue')
          },
          {
            path: 'releases/:mode(plan|live|back)',
            redirect: (to) => ({
              name: 'DeliveryReleases',
              params: { projectId: to.params.projectId },
              query: { state: { live: 'PUBLISHED', back: 'ROLLED_BACK', plan: 'PLANNED' }[to.params.mode] }
            })
          },
          {
            path: 'releases',
            name: 'DeliveryReleases',
            component: () => import('@/delivery/Releases.vue')
          },
          {
            path: 'metrics',
            name: 'DeliveryMetrics',
            redirect: (to) => ({ name: 'BoardWithoutSprint', params: { projectId: to.params.projectId } })
          },
          {
            path: 'workflow',
            name: 'DeliveryWorkflow',
            redirect: { name: 'BoardWithoutSprint' }
          },
          {
            path: 'sprints',
            name: 'SprintList',
            component: () => import('@/views/SprintList.vue')
          },
          {
            path: 'backlog',
            name: 'Backlog',
            redirect: { name: 'Requirements', query: { status: 'UNPLANNED' } }
          },
          {
            path: 'issues',
            name: 'IssueList',
            component: () => import('@/views/IssueList.vue')
          },
          {
            path: 'files',
            name: 'FileList',
            redirect: { name: 'Knowledge' }
          },
          {
            path: 'files/:folderId',
            name: 'Folder',
            redirect: (to) => ({
              name: 'Knowledge',
              params: { projectId: to.params.projectId },
              query: { folder: to.params.folderId }
            })
          },
          {
            path: 'docs',
            name: 'DocList',
            redirect: (to) => ({ name: 'Knowledge', params: to.params, query: to.query })
          },
          {
            path: 'doc/:docId',
            name: 'DocDetails',
            component: () => import('@/views/DocDetails.vue')
          },
          {
            path: 'charts/burndown/:sprintId',
            name: 'BurndownChart',
            redirect: (to) => ({ name: 'BoardWithoutSprint', params: { projectId: to.params.projectId } })
          },
          {
            path: 'charts/velocity',
            name: 'VelocityChart',
            redirect: (to) => ({ name: 'BoardWithoutSprint', params: { projectId: to.params.projectId } })
          },
          {
            path: 'charts/cumulative/:sprintId',
            name: 'CumulativeFlowChart',
            redirect: (to) => ({ name: 'BoardWithoutSprint', params: { projectId: to.params.projectId } })
          },
          {
            path: 'tags',
            name: 'Tags',
            component: () => import('@/views/TagList.vue')
          },
          {
            path: 'invitations',
            name: 'InvitationList',
            component: () => import('@/views/InvitationList.vue')
          },
          {
            path: 'components',
            name: 'Components',
            redirect: (to) => ({ name: 'BoardWithoutSprint', params: { projectId: to.params.projectId } })
          },
          {
            path: 'details',
            name: 'ProjectDetails',
            component: () => import('@/views/ProjectDetails.vue')
          },
          {
            path: 'test/cases',
            name: 'TestCaseList',
            component: () => import('@/views/testing/TestCaseList.vue')
          },
          {
            path: 'test/cases/:testCaseId/edit',
            name: 'TestCaseEdit',
            component: () => import('@/views/testing/TestCaseEdit.vue')
          },
          {
            path: 'test/cases/:testCaseId',
            name: 'TestCaseDetails',
            component: () => import('@/views/testing/TestCaseDetails.vue')
          },
          {
            path: 'test/plans',
            name: 'TestPlanList',
            component: () => import('@/views/testing/TestPlans.vue')
          },
          {
            path: 'test/plans/:testPlanId',
            name: 'TestPlanDetails',
            component: () => import('@/views/testing/TestPlanDetails.vue')
          },
          {
            path: 'test/runs',
            name: 'TestRunList',
            redirect: (to) => ({ name: 'TestPlanList', params: to.params, query: { ...to.query, view: 'runs' } })
          },
          {
            path: 'test/reports',
            name: 'TestReportList',
            redirect: (to) => ({ name:'TestPlanList', params:to.params,query:{...to.query,view:'reports'} })
          },
          {
            path: 'test/reports/:reportId',
            name: 'TestReportDetails',
            component: () => import('@/views/testing/TestReportDetails.vue')
          }
        ]
      }
    ]
  },
  {
    path: '/public',
    name: 'PublicLayout',
    component: () => import('@/components/layout/PublicLayout.vue'),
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
        component: () => import('@/views/Login.vue')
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
