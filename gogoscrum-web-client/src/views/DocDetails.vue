<template>
  <div ref="docDetailsPage" :class="`project-doc-content page ${inFullscreen ? 'fullscreen' : ''}`">
    <div v-if="!editing" class="filter-row">
      <div class="left-part">
        <el-button text type="primary" @click="goBack" icon="ArrowLeft" class="text-icon-btn">
          {{ $t('docView.header.back') }}
        </el-button>
        <el-button
          text
          type="primary"
          v-if="canEdit"
          @click="editDoc"
          icon="Edit"
          class="text-icon-btn">
          {{ $t('docView.header.edit') }}
        </el-button>
      </div>

      <div class="flex items-center right-part">
        <DocPublicAccessPop v-if="canEdit" :doc="doc">
          <template #reference>
            <el-switch
              v-model="doc.publicAccess"
              size="small"
              :active-text="$t('docView.msg.allowPublicAccess')"
              @change="updatePublicAccess" />
          </template>
        </DocPublicAccessPop>

        <span v-if="doc.id && !canEdit" class="delivery-muted">只读 · 仅作者、项目经理和管理员可编辑</span>
      </div>
    </div>
    <div class="main">
      <div v-if="editing">
        <el-input
          ref="docTitleInput"
          v-model="doc.name"
          class="title-input"
          :placeholder="$t('docView.titlePlaceholder')"
          :maxlength="128" />
        <tinymce ref="editor" v-model="doc.content" :menubar="false" :height="520" :dark="dark" />
      </div>
      <div v-else>
        <div class="title">
          <span>{{ doc.name }}</span>
        </div>
        <div v-html="doc.content"></div>
        <div v-if="doc.updatedBy" class="desc flex items-center mt-32px">
          <Avatar :name="doc.updatedBy.nickname" :size="20" :src="doc.updatedBy.avatarUrl"></Avatar>
          <span class="ml-2">
            {{
              $t('docView.header.lastEdit', {
                updatedBy: doc.updatedBy.nickname,
                updatedTime: doc.updatedTimeFormatted
              })
            }}
          </span>
        </div>
      </div>
    </div>
    <div v-if="editing" class="footer">
      <el-button type="primary" text @click="toggleFullscreen">
        <template #icon>
          <span :class="`iconfont ${inFullscreen ? 'icon-full-screen-cancel' : 'icon-full-screen'}`" />
        </template>
        {{ inFullscreen ? $t('docView.exitFullScreen') : $t('docView.intoFullScreen') }}</el-button
      >
      <div class="flex items-center">
        <span class="desc mr-6">{{ lastSavedTip }}</span>
        <el-button v-if="!inFullscreen" @click="goBack">{{ $t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" :disabled="!docModified" @click="saveDoc">{{
          $t('common.save')
        }}</el-button>
      </div>
    </div>
  </div>
</template>

<script>
import { docApi } from '@/api/doc.js'
import Tinymce from '@/components/common/Tinymce.vue'
import { ElNotification } from 'element-plus'
import utils from '@/utils/util'
import { useMe } from '@/v3/core'
import DocPublicAccessPop from '@/components/doc/DocPublicAccessPop.vue'
import Avatar from '@/components/common/Avatar.vue'

export default {
  name: 'DocDetails',
  setup() {
    return { access: useMe() }
  },
  components: {
    Tinymce,
    DocPublicAccessPop,
    Avatar
  },
  data() {
    return {
      categories:[],doc: {
        projectId: this.$route.params.projectId,
        name: '',
        content: ''
      },
      originDoc: {
        name: '',
        content: ''
      },
      saving: false,
      inFullscreen: false,
      lastSavedTip: '',
      dark: this.$store.get('darkMode') || false
    }
  },
  computed: {
    canEdit() {
      if (String(this.doc.projectId) !== String(this.$route.params.projectId)) return false
      if (this.$route.params.docId !== 'new' && !this.doc.id) return false
      return this.access.can.manageSettings || (this.access.can.formal &&
        (!this.doc.id || String(this.doc.createdBy?.id) === this.access.userId))
    },
    editing() {
      return this.canEdit && (this.$route.params.docId === 'new' || this.$route.query.type === 'edit')
    },
    docModified() {
      return this.originDoc.categoryId!=this.doc.categoryId || this.originDoc.name != this.doc.name || this.originDoc.content != this.doc.content
    }
  },
  created() {
    if(this.$route.params.docId==='new')this.doc.folderId=this.$route.query.folder||null
    const docId = this.$route.params.docId
    if (docId !== 'new') {
      this.getDoc(docId)
    }
  },
  beforeUnmount() {
    clearInterval(this.timer)
    for (const event of ['fullscreenchange', 'mozfullscreenchange', 'MSFullscreenChange', 'webkitfullscreenchange'])
      document.removeEventListener(event, this.quitFullscreen)
  },
  watch: {
    editing: {
      immediate: true,
      handler(active) {
        clearInterval(this.timer)
        if (!active) return
        this.$nextTick(() => this.$refs.docTitleInput?.focus())
        this.autoSave()
        for (const event of ['fullscreenchange', 'mozfullscreenchange', 'MSFullscreenChange', 'webkitfullscreenchange'])
          document.addEventListener(event, this.quitFullscreen)
      }
    }
  },
  methods: {
    getDoc(id) {
      if (id && id > 0) {
        docApi.getById(id).then((res) => {
          this.doc = this.formatDoc(res.data)
          this.backup()
        })
      }
    },
    formatDoc(doc) {
      return utils.formatCreateUpdateTime(doc)
    },
    autoSave() {
      this.timer=setInterval(() => {
        if (this.docModified&&!this.saving) {
          this.saveDoc()
        }
      }, 30 * 1000)
    },
    backup() {
      this.originDoc.categoryId=this.doc.categoryId
      this.originDoc.name = this.doc.name
      this.originDoc.content = this.doc.content
    },
    editDoc() {
      this.$router.push({
        name: 'DocDetails',
  setup() {
    return { access: useMe() }
  },
        params: { docId: this.doc.id },
        query: { ...this.$route.query, type: 'edit' }
      })
    },
    toggleFullscreen() {
      utils.toggleFullscreen(this.$refs.docDetailsPage)
      this.inFullscreen = !this.inFullscreen
    },
    quitFullscreen() {
      if (!document.webkitIsFullScreen && !document.mozFullScreen && !document.msFullscreenElement) {
        this.inFullscreen = false
      }
    },
    updatePublicAccess() {
      if (!this.canEdit) return
      const apiCall = this.doc.publicAccess ? docApi.setPublicAccess : docApi.deletePublicAccess
      apiCall(this.doc.id).then((res) => {
        this.doc = this.formatDoc(res.data)
        this.$message.success(
          this.doc.publicAccess
            ? this.$t('docView.msg.publicAccessEnabled')
            : this.$t('docView.msg.publicAccessDisabled')
        )
      })
    },
    saveDoc() {
      if (!this.editing || this.saving) return
      if (!this.doc.name) {
        this.doc.name = this.$t('docView.defaultTitle')
      }
      this.saving = true
      docApi
        .save(this.doc)
        .then((res) => {
          this.doc = this.formatDoc(res.data)
          this.backup()
          ElNotification.success({
            message: this.$t('docView.docSaved'),
            position: 'bottom-left',
            duration: 3000,
            appendTo: this.$refs.docDetailsPage
          })
          this.lastSavedTip = this.$t('docView.lastSavedTip', { updatedTime: this.doc.updatedTimeFormatted })
        })
        .finally(() => {
          setTimeout(() => {
            this.saving = false
          }, 300)
        })
    },
    goBack() {
      this.$router.push({name:'Knowledge',query:this.doc.folderId?{folder:this.doc.folderId}:{}})
    }
  }
}
</script>

<style lang="less" scoped>
.project-doc-content {
  display: flex;
  flex-direction: column;
  word-break: break-word;

  &.fullscreen {
    background-color: var(--el-bg-color);
  }

  .header {
    display: flex;
    justify-content: space-between;
    align-items: center;
    height: 32px;
    margin: 10px 0 20px 0;
  }
  .main {
    .title {
      height: auto;
      outline: 0;
      resize: none;
      width: 100%;
      font-size: 28px;
      font-weight: 700;
      text-align: center;
      margin-bottom: 10px;
      padding-bottom: 5px;
    }
    :deep(.el-input__inner) {
      .title();
    }
  }
  .footer {
    display: flex;
    justify-content: space-between;
    margin-top: 20px;
  }
}
</style>

<style lang="less">
.project-doc-content {
  .title-input {
    --el-color-primary: transparent;
    --el-border-color: transparent;
    --el-border-color-hover: transparent;
  }

  &.fullscreen {
    .tox-tinymce {
      height: calc(100vh - 200px) !important;
      min-height: 150px;
    }
  }
}
</style>
