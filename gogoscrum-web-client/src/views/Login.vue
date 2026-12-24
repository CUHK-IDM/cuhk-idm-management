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
        @keyup.enter.native="submitForm()">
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
          <el-button type="primary" class="btn-login" :loading="submitting" @click="submitForm()">{{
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
      userApi
        .isSignupAllowed()
        .then((res) => {
          this.signupAllowed = res.data
        })
        .catch((error) => {
          console.error('failed to fetch signup setting', error)
        })
    },
    handleRememberMeChange() {
      console.log('Remember me flag changed: ', this.loginForm.rememberMe)
      this.$store.set('loginPageRememberMeFlag', this.loginForm.rememberMe)
    },
    async changePassword(){
      if (this.newPassword.length<8 || this.newPassword!==this.confirmPassword || this.newPassword===this.loginForm.password){this.msg='新密码至少 8 位，两次输入应相同，且不能与临时密码相同';return}
      await userApi.csrf()
      await userApi.updatePassword({oldPassword:this.loginForm.password,newPassword:this.newPassword})
      await userApi.logout()
      this.loginForm.password=this.newPassword
      this.changeRequired=false
      this.msg=''
      await userApi.csrf()
      await this.$nextTick()
      this.submitForm()
    },
    submitForm() {
      this.$refs['loginForm'].validate((valid) => {
        if (valid) {
          this.submitting = true
          userApi
            .login(qs.stringify({ ...this.loginForm }), {
              headers: {
                accept: 'application/json',
                'accept-language': 'UTF-8',
                'content-type': 'application/x-www-form-urlencoded'
              }
            })
            .then((res) => {
              if (res.data.status === '401.1') {
                this.msg = this.$t('signin.msg.badCrendential')
                this.submitting = false
              } else {
                if(res.data.user.mustChangePassword){this.changeRequired=true;this.msg='';return}
                resetProjectSession()
                this.$store.set('user',res.data.user)
                if(localStorage.getItem('lastUrl') || this.$store.get('lastBoard-'+res.data.user.id)){utils.afterLogin(res.data.user);return}
                import('@/api/project').then(async({projectApi})=>{
                  const results=(await projectApi.search({page:1,pageSize:2})).data.results
                  if(results.length!==1){utils.afterLogin(res.data.user);return}
                  let p=(await projectApi.getById(results[0].id)).data
                  let s=p.sprints?.find(v=>!v.backlog&&Date.parse(v.startDate)<=Date.now()&&Date.parse(v.endDate)>=Date.now())
                  this.$router.push('/projects/'+p.id+(s?'/boards/'+s.id:'/backlog'))
                })
              }
            })
            .catch((err) => {
              console.error('login error', err)
            })
            .finally(() => {
              this.submitting = false
            })
        } else {
          return false
        }
      })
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
      margin: 8px 48px;
      height: 30px;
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
