<template>
  <div></div>
</template>

<script setup>
import { resetProjectSession } from '@/v3/core'
import { userApi } from '@/api/user'
import { useRouter } from 'vue-router'
import store from '@/modules/store'
import { onMounted } from 'vue'

const router = useRouter()
onMounted(() => {
  userApi.logout().then(() => {
    resetProjectSession()
    store.remove('user')
    store.remove('loginPageRememberMeFlag')
    document.querySelector('html').classList.remove('dark')
    if (router.currentRoute.value.name === 'Logout') router.replace({ name: 'Homepage' })
    userApi.csrf()
  })
})
</script>
