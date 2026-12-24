<template>
  <el-container class="public-layout-container">
    <el-header class="header">
      <router-link v-if="!['Login', 'Register'].includes($route.name)" :to="{ name: 'Homepage' }" class="logo-container">
        <img src="/idm-lab.svg" class="logo idm-logo" alt="IDM · Intelligent Decision-Making Laboratory" />
      </router-link>
      <div class="links-container">
        <!-- <a
          v-if="!isInMobile"
          href="https://github.com/gogoscrum/gogoscrum-rest-service"
          target="_blank"
          class="github-badge">
          <el-image
            src="https://img.shields.io/github/stars/gogoscrum/gogoscrum-rest-service?style=flat&logo=github&color=0d9c89">
            <template #error>
              <span style="visibility: hidden">If cannot access Github, just don't show the badge.</span>
            </template>
          </el-image>
        </a> -->
        <div class="link-item">
          <router-link :to="{ name: 'Login' }">{{ $t('homepage.header.signin') }}</router-link>
        </div>
        <!-- <div class="link-item">
          <router-link :to="{ name: 'Register' }">{{ $t('homepage.header.signup') }}</router-link>
        </div> -->
        <div class="link-item">
          <router-link :to="{ name: 'OpenSource' }">{{ $t('homepage.header.opensource') }}</router-link>
        </div>
        <div class="link-item">
          <a href="https://college.gogoscrum.com" target="_blank" rel="noopener">{{ $t('homepage.header.academy') }}</a>
        </div>
        <LanguageSelector class="link-item" @languageChanged="languageChanged" />
      </div>
    </el-header>
    <el-main class="body">
      <router-view />
    </el-main>
    <el-footer class="footer">
      <div v-if="$route.name === 'Login'" class="copy-right-row idm-footer">
        <img src="/idm-lab.svg" height="24" alt="IDM" />
        <span>版权所有 © IDM实验室</span>
        <el-popover placement="top" :width="300" trigger="click">
          <template #reference><button type="button">开源致谢</button></template>
          <img src="@/assets/images/logo-black.png" height="16" alt="GoGoScrum" />
          <p>{{ $t('homepage.footer.company') }}</p>
        </el-popover>
      </div>
      <div v-else class="copy-right-row">
        <img src="@/assets/images/logo-black.png" class="upstream-logo" alt="GoGoScrum" />
        <span>{{ $t('homepage.footer.company') }}</span>

        <el-popover v-if="lang === 'cn'" placement="top" width="600">
          <template #reference>
            <img src="@/assets/images/qr-icon.png" class="qr-code-icon" />
          </template>
          <template #default>
            <ContactPop />
          </template>
        </el-popover>
      </div>
    </el-footer>
  </el-container>
</template>

<script>
import utils from '@/utils/util'
import LanguageSelector from '@/components/common/LanguageSelector.vue'
import ContactPop from '@/components/common/ContactPop.vue'

export default {
  name: 'PublicLayout',
  components: {
    LanguageSelector,
    ContactPop
  },
  data() {
    return {
      lang: localStorage['locale'] || utils.getLang()
    }
  },
  computed: {
    isInMobile() {
      return utils.isInMobile()
    }
  },
  watch: {},
  created() {},
  mounted() {},
  methods: {
    languageChanged(lang) {
      this.lang = lang
    }
  }
}
</script>

<style lang="less" scoped>
.public-layout-container {
  .header {
    height: auto;
    min-height: 60px;
    display: flex;
    justify-content: space-between;
    align-items: center;
    flex-flow: wrap;
    padding: 0 20px;

    .logo-container {
      display: flex;

      @media only screen and (max-width: 520px) {
        margin: 20px auto;
      }
    }

    .logo {
      height: 36px;
    }

    .links-container {
      margin-left: auto;
      display: flex;
      align-items: center;
      align-content: center;

      @media only screen and (max-width: 520px) {
        margin: 0 auto;
      }

      .link-item {
        font-size: 16px;
        font-weight: bold;
        padding: 3px 12px;
        border-radius: 5px;
        margin-left: 10px;

        &:hover {
          background-color: var(--el-color-primary-light-9);
        }
      }

      .github-badge {
        display: flex;
        align-items: center;
        margin-right: 30px;

        img {
          width: 20px;
          height: 20px;
        }
      }
    }
  }

  .body {
    min-height: calc(100vh - 100px);
    padding: 0;
  }

  .footer {
    padding: 0 8px;
    justify-content: center;
    text-align: center;
    font-size: 12px;
    color: #cccccc;
    font-weight: bold;
    margin: 10px 0;
    height: unset;

    .idm-footer {
      gap: 12px;
      color: #787d89;
      font-weight: normal;
      button {
        border: 0;
        padding: 0;
        background: transparent;
        color: inherit;
        font-size: inherit;
        cursor: pointer;
      }
    }
    .upstream-logo {
      width: auto;
      height: 14px;
      margin: 0 10px;
    }

    .copy-right-row {
      display: flex;
      flex-wrap: wrap;
      row-gap: 6px;
      align-items: center;
      justify-content: center;
    }

    .qr-code-icon {
      margin-left: 20px;
      width: 12px;
      height: 12px;
      cursor: pointer;
      opacity: 60%;
    }
  }
}
</style>
