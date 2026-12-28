import { createRouter, createWebHistory } from 'vue-router'
import store from '@/modules/store'
import BaseLayout from '@/components/layout/BaseLayout.vue'
import Login from '@/views/Login.vue'

const routes = [
  {
    path: '/',
    name: 'Homepage',
    component: BaseLayout,
    redirect: {
      name: 'AdminLayout'
    },
    children: [
      {
        path: '/login',
        name: 'Login',
        component: Login
      },
      {
        path: '/logout',
        name: 'Logout',
        component: () => import('@/views/Logout.vue')
      },
      {
        path: '/',
        name: 'AdminLayout',
        component: () => import('@/components/layout/AdminLayout.vue'),
        redirect: {
          name: 'UserList'
        },
        children: [
          {
            path: 'projects',
            name: 'ProjectList',
            component: () => import('@/views/ProjectList.vue')
          },
          {
            path: 'users',
            name: 'UserList',
            component: () => import('@/views/UserList.vue')
          },

          {
            path: 'settings',
            name: 'SettingEdit',
            component: () => import('@/views/SettingEdit.vue')
          }
        ]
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
  const publicRoutes = ['BaseLayout', 'Login']
  if (!publicRoutes.includes(to.name) && !user) {
    localStorage.setItem('lastUrl', to.fullPath)
    console.warn('Requested url rejected: ' + to.fullPath)
    next({ name: 'Login' })
    return
  }

  next()
})

export default router
