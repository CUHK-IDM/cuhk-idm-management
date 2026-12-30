<template>
  <div class="page login-page">
    <div class="login-panel">
      <div class="title">
        <router-link :to="{ name: 'Homepage' }">
          <div class="logo-container">
            <img src="/idm-lab.svg" class="logo idm-logo" alt="IDM · Intelligent Decision-Making Laboratory" />
          </div>
        </router-link>
        <span>{{ $t('signin.title') }}</span>
      </div>
      <div class="alert-container">
        <el-alert v-if="msg" :closable="false" :title="msg" type="error" center show-icon />
      </div>
      <el-form v-if="changeRequired" @submit.prevent="changePassword">
        <p style="margin:0 0 15px">首次使用或密码已重置，请设置新的登录密码。</p>
        <el-form-item><el-input type="password" show-password v-model="newPassword" placeholder="新密码，至少 8 位"/></el-form-item>
        <el-form-item><el-input type="password" show-password v-model="confirmPassword" placeholder="再次输入新密码"/></el-form-item>
        <el-button type="primary" native-type="submit" style="width:100%">修改密码并重新登录</el-button></el-form>
      <el-form v-else
        class="login-form"
        ref="loginForm"
        :model="loginForm"
        :rules="rules"
        size="large"
        @submit.prevent="submitForm">
        <el-form-item prop="username">
          <el-input v-model="loginForm.username" :placeholder="$t('signin.username')" clearable></el-input>
        </el-form-item>
        <el-form-item prop="password">
          <el-input
            v-model="loginForm.password"
            type="password"
            :placeholder="$t('signin.password')"
            show-password
            clearable></el-input>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" class="btn-login" :loading="submitting" native-type="submit">{{
            $t('signin.btn')
          }}</el-button>
        </el-form-item>
        <el-form-item>
          <div class="flex justify-between w-full small-text">
            <el-checkbox v-model="loginForm.rememberMe" class="remember-me" @change="handleRememberMeChange">{{
              $t('signin.rememberme')
            }}</el-checkbox>
            <div v-if="signupAllowed" class="register">
              <router-link :to="{ name: 'Register' }">{{ $t('signin.signup') }}</router-link>
            </div>
          </div>
        </el-form-item>
      </el-form>
      <OauthLogins v-if="signupAllowed" />
    </div>
  </div>
</template>

<script>
import qs from 'qs'
import { initialProjectFilter, projectApi, withProjectEntry } from '@/api/project'
import { resetProjectSession } from '@/v3/core'
import utils from '@/utils/util.js'
import { userApi } from '@/api/user'
import OauthLogins from '@/components/user/OauthLogins.vue'

export default {
  name: 'Login',
  components: {
    OauthLogins
  },
  data() {
    return {
      msg: '',
      changeRequired:false,newPassword:'',confirmPassword:'',
      loginForm: {
        username: '',
        password: '',
        rememberMe: this.$store.get('loginPageRememberMeFlag') || false
      },
      rules: {
        username: [
          {
            required: true,
            message: this.$t('signin.msg.missingUsername'),
            tigger: 'blur'
          }
        ],
        password: [
          {
            required: true,
            message: this.$t('signin.msg.missingPassword'),
            tigger: 'blur'
          }
        ]
      },
      submitting: false,
      signupAllowed: false
    }
  },
  created() {
    this.fetchSignupAllowed()
  },
  mounted() {},
  methods: {
    fetchSignupAllowed() {
      userApi.prepareLogin()
        .then(async () => {
          if (!this.submitting && this.$route.name === 'Login') this.signupAllowed = (await userApi.isSignupAllowed()).data
        })
        .catch(() => { this.signupAllowed = false })
    },
    handleRememberMeChange() {
      console.log('Remember me flag changed: ', this.loginForm.rememberMe)
      this.$store.set('loginPageRememberMeFlag', this.loginForm.rememberMe)
    },
    async changePassword(){
      if (this.newPassword.length<8 || this.newPassword!==this.confirmPassword || this.newPassword===this.loginForm.password){this.msg='新密码至少 8 位，两次输入应相同，且不能与临时密码相同';return}
      try {
        await userApi.csrf()
        await userApi.updatePassword({oldPassword:this.loginForm.password,newPassword:this.newPassword})
      } catch (err) {
        if (err?.config?.url === '/api/csrf') this.msg = this.$t('signin.msg.unavailable')
        return
      }
      // 改密已成功，退出失败时也要返回登录表单，不要再提交旧密码。
      try { await userApi.logout() } catch {
        this.changeRequired = false
        this.loginForm.password = ''
        this.msg = this.$t('signin.msg.passwordUpdated')
        return
      }
      this.loginForm.password=this.newPassword
      this.changeRequired=false
      this.msg=''
      await this.$nextTick()
      this.submitForm()
    },
    async enterProject(user) {
      resetProjectSession()
      this.$store.set('user', user)
      if (localStorage.getItem('lastUrl') || this.$store.get('lastBoard-' + user.id)) {
        return utils.afterLogin(user)
      }
      // 已登录，项目定位失败时仍可进入项目列表，无需再次提交密码。
      try {
        const options = { timeout: 6000 }
        const filter = initialProjectFilter(this.$store.get('myProjectListPageSize'))
        const { data: page } = await projectApi.search(filter, options)
        if (Number(page.totalElements) === 1 && page.results.length === 1) {
          const project = (await projectApi.getById(page.results[0].id, options)).data
          const sprint = project.sprints?.find(s => !s.backlog && Date.parse(s.startDate) <= Date.now() && Date.parse(s.endDate) >= Date.now())
          return withProjectEntry(user.id, String(project.id), project, () =>
            this.$router.push('/projects/' + project.id + (sprint ? '/boards/' + sprint.id : '/backlog')))
        }
        return withProjectEntry(user.id, 'list', page, () => this.$router.push({ name: 'MyProjects' }))
      } catch {
        // HTTP 错误由拦截器提示。
      }
      return this.$router.push({ name: 'MyProjects' })
    },
    async submitForm() {
      if (this.submitting || this.changeRequired) return
      this.submitting = true
      this.msg = ''
      try {
        if (!await this.$refs.loginForm.validate().catch(() => false)) return
        // 在等待认证时并行加载项目外框代码，认证成功后才请求项目数据。
        import('@/components/layout/BaseLayout.vue').catch(() => {})
        const { data } = await userApi.login(qs.stringify({ ...this.loginForm }), {
          headers: { accept: 'application/json', 'content-type': 'application/x-www-form-urlencoded' }
        })
        if (data?.status === '401.1') {
          this.msg = this.$t('signin.msg.badCrendential')
        } else if (!data?.user?.id) {
          this.msg = this.$t('signin.msg.loginFailed')
        } else if (data.user.mustChangePassword) {
          this.changeRequired = true
        } else {
          await this.enterProject(data.user)
        }
      } catch (err) {
        const timeout = ['ECONNABORTED', 'ETIMEDOUT'].includes(err?.code)
        let key = 'loginFailed'
        if (err?.status === 401) key = 'badCrendential'
        else if (err?.status === 403 || err?.data?.code === 'deliverySessionChanged') key = 'expired'
        else if (timeout) key = err.config?.url === '/api/login' ? 'loginTimeout' : 'checkTimeout'
        else if (err?.status >= 500 || err?.code === 'ERR_NETWORK') key = 'unavailable'
        this.msg = this.$t('signin.msg.' + key)
      } finally {
        this.submitting = false
      }
    }
  }
}
</script>

<style lang="less">
.login-page {
  .remember-me {
    .el-checkbox__label {
      font-size: 13px;
      color: #9797a6;
    }
  }
}
</style>

<style lang="less" scoped>
.login-page {
  min-height: 600px;
  display: flex;

  .login-panel {
    width: min(360px, calc(100vw - 40px));
    border-radius: 4px;
    margin: auto;

    .logo-container {
      margin-bottom: 20px;
    }

    .logo {
      display: block;
      width: min(248px, 90%);
      height: auto;
      margin: 0 auto;
    }

    & > .title {
      font-size: 24px;
      font-weight: 500;
      color: #27272d;
      text-align: center;
      padding-top: 20px;
    }

    .alert-container {
      margin: 8px 0;
      min-height: 30px;
      padding: 10px 0;

      .el-alert {
        padding: 5px 10px;
      }
    }

    .login-form {
      // margin: 0 48px;
      padding-bottom: 10px;
      .btn-login {
        margin-top: 10px;
        width: 100%;
      }

      .register {
        font-weight: bold;
        float: right;
        cursor: pointer;
      }
    }
  }
}
</style>
