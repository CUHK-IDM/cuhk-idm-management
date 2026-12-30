<template>
  <el-container class="base-layout-container">
    <el-header class="layout-header">
      <div class="flex items-center">
        <div class="logo-container hidden-xs-only">
          <img src="/idm-lab.svg" class="logo idm-logo" alt="IDM · Intelligent Decision-Making Laboratory" />
        </div>
        <el-dropdown trigger="click" @command="projectChanged" @visible-change="loadProjects" placement="bottom-start">
          <span class="select-project selector flex">
            <Avatar
              v-if="currentProject.name"
              :name="currentProject.name"
              :size="24"
              :src="currentProject.avatar?.url"
              :rounded="false"
              class="mr-2"></Avatar>
            <div class="current-project-name">
              {{ currentProject?.name || $t('baseLayout.header.project.placeholder') }}
            </div>
            <el-icon><CaretBottom /></el-icon>
          </span>
          <template #dropdown>
            <el-dropdown-menu class="header-project-dropdown-list" :class="{ wider: projects?.length }">
              <el-dropdown-item command="newProject">
                <div class="flex items-center py-1 font-medium">
                  <el-icon size="16" class="ml-4px !mr-10px"><Plus /></el-icon>
                  {{ $t('baseLayout.header.newProject') }}
                </div>
              </el-dropdown-item>
              <el-dropdown-item v-if="loadingProjects" disabled><el-icon class="is-loading"><Loading /></el-icon></el-dropdown-item>
              <el-dropdown-item v-for="projectItem in projects" :key="projectItem.id" :command="projectItem.id">
                <div
                  :class="`project-option-wrapper ${
                    currentProject.id == projectItem.id ? 'dropdown-item-selected' : ''
                  }`"
                  :title="projectItem.name">
                  <Avatar
                    :name="projectItem.name"
                    :size="24"
                    :src="projectItem.avatar?.url"
                    :rounded="false"
                    class="min-w-24px mr-2"></Avatar>
                  <div class="project-name">{{ projectItem.name }}</div>
                </div>
              </el-dropdown-item>
              <el-dropdown-item v-if="projects?.length" command="allMyProjects">
                <el-icon size="20" class="ml-3px !mr-8px"><Menu /></el-icon>
                <div class="font-bold">{{ $t('baseLayout.header.project.showAll') }}</div>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div><div class="right-links">
        <div v-if="currentProject?.id" class="search-container selector hidden-xs-only" title="搜索本项目需求、任务和缺陷" aria-label="搜索本项目需求、任务和缺陷" @click="showIssueFinder">
          <issue-finder
            v-if="issueFinderVisible"
            :projectId="currentProject.id"
            @change="issueSelected"
            @blur="issueFinderBlur"></issue-finder>
          <el-icon><Search /></el-icon>
        </div>
        <div
          v-if="currentProject?.id"
          class="project-member-count selector"
          :title="$t('baseLayout.header.projectMember')"
          @click="$router.push({name:'DeliveryTeams',params:{projectId:currentProject.id}})">
          <span class="iconfont icon-ico-user-group-off project-members-icon" />
          <span class="member-count">{{ currentProject?.projectMembers?.length }}</span>
        </div>

        <project-help v-if="currentProject?.id && String(currentProject.id) === $route.params.projectId" :key="currentProject.id" />
        <notice-bell />

        <el-dropdown trigger="click" @command="userDropCommand">
          <div class="selector current-user-info">
            <avatar :name="currentUser.nickname" :src="currentUser.avatar?.url" :size="20" showName />
            <el-icon class="ml-1"><CaretBottom /></el-icon>
          </div>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="dark" :icon="darkMode?'Sunny':'Moon'">{{darkMode?'浅色模式':'深色模式'}}</el-dropdown-item>
              <el-dropdown-item command="UserInfo" icon="User">
                {{ $t('baseLayout.header.profile') }}
              </el-dropdown-item>
              <el-dropdown-item v-if="currentUser.admin" command="AdminConsole" icon="Monitor" divided>
                {{ $t('baseLayout.header.adminConsole') }}
              </el-dropdown-item>
              <el-dropdown-item v-if="lang === 'cn'" divided @click.prevent>
                <el-dropdown placement="left">
                  <div class="flex items-center">
                    <el-icon><ChatLineRound /></el-icon> 帮助与社区
                  </div>
                  <template #dropdown>
                    <ContactPop />
                  </template>
                </el-dropdown>
              </el-dropdown-item>
              <el-dropdown-item v-else divided @click.prevent>
                <el-dropdown placement="left">
                  <div class="flex items-center">
                    <el-icon><ChatLineRound /></el-icon> Community
                  </div>
                  <template #dropdown>
                    <div class="community-popover-container discord">
                      <img src="@/assets/images/discord.png" class="discord-icon" />
                      <a href="https://discord.gg/FBdf43BZ" target="_blank"> Join gogoscrum user group on Discord </a>
                    </div>
                  </template>
                </el-dropdown>
              </el-dropdown-item>

              <el-dropdown-item divided command="Logout" icon="SwitchButton">
                {{ $t('baseLayout.header.signout') }}
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </el-header>
    <el-main class="layout-body" v-loading="loading">
      <template v-if="projectId">
        <router-view v-if="currentProject.id===projectId && projectId===$route.params.projectId" :key="projectId"/>
      </template>
      <template v-else>
        <router-view />
      </template>
    </el-main>
    <project-edit
      v-if="projectDialogVisible"
      @projectFormClosed="projectFormClosed"
      @projectSaved="projectSaved"
      @projectDeleted="projectDeleted"
      :originalProject="editProject" />
    <sprint-edit
      v-if="editSprintDialogVisible"
      :sprintId="sprintId"
      :project="{ id: projectId, owner: currentProject.owner }"
      @sprintFormClosed="sprintFormClosed"
      @sprintSaved="sprintSaved"
      @sprintDeleted="sprintDeleted" />
    <project-member
      :project.async="currentProject"
      :originalUserDrawerVisible="editMemberDrawerVisible"
      @onDrawerClosed="drawerClosed" />
    <user-info v-if="userInfoDialogVisible" @userInfoClosed="userInfoClosed" @userInfoUpdated="userInfoUpdated" />
  </el-container>
</template>

<script>
import { projectApi, takeProjectEntry } from '@/api/project.js'
import { enterProjectIdentity } from '@/v3/core'
import { userApi } from '@/api/user.js'
import utils from '@/utils/util'
import ProjectEdit from '@/components/project/ProjectEdit.vue'
import SprintEdit from '@/components/sprint/SprintEdit.vue'
import ProjectMember from '@/components/user/ProjectMember.vue'
import Avatar from '@/components/common/Avatar.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import UserInfo from '@/components/user/UserInfo.vue'
import LanguageSelector from '@/components/common/LanguageSelector.vue'
import IssueFilter from '@/components/issue/IssueFilter.vue'
import IssueFinder from '@/components/issue/IssueFinder.vue'
import ContactPop from '@/components/common/ContactPop.vue'
import ProjectHelp from '@/v3/ProjectHelp.vue'
import NoticeBell from '@/v3/NoticeBell.vue'
import 'element-plus/theme-chalk/display.css'

export default {
  name: 'BaseLayout',
  components: {
    Avatar,
    ProjectEdit,
    SprintEdit,
    ProjectMember,
    UserInfo,
    StatusTag,
    LanguageSelector,
    IssueFilter,
    IssueFinder,
    ContactPop,
    ProjectHelp,
    NoticeBell
  },
  data() {
    return {
      currentUser: this.$store.get('user'),
      lang: localStorage['locale'] || utils.getLang(),
      projects: [],
      projectId: null,
      currentProject: {},
      currentSprint: {},
      showingBoard: false,
      editMemberDrawerVisible: false,
      filter: {
        dueTimePast: false,
        types: [],
        priorities: [],
        assignees: [],
        tags: []
      },
      projectDialogVisible: false,
      editSprintDialogVisible: false,
      editProject: {},
      editSprint: {},
      userInfoDialogVisible: false,
      boardInFullscreen: false,
      loading: false,
      loaded: false,
      loadingProjects: false,
      projectRequest: 0,
      editingIssue: {},
      issueFinderVisible: false,
      darkMode: this.$store.get('darkMode') || false,
      miniMode: false
    }
  },
  computed: {},
  watch: {
    $route(to) {
      this.showingBoard=['Board','BoardWithoutSprint'].includes(to.name)
      const id=to.params.projectId
      if(id&&id!==this.projectId)this.selectProject(id)
      if(!id)this.resetCurrentProject()
    }
  },
  created() {
    this.projectId = this.$route.params.projectId
    this.sprintId = this.$route.params.sprintId
    this.showingBoard = this.$route.name === 'Board'

    if (this.lang !== 'cn') {
      utils.changeMetaForI18n()
    }

    if (this.projectId) this.selectProject(this.projectId)
  },
  beforeUnmount() {
    this.projectRequest++
  },
  mounted() {
    let that = this

    if (document.addEventListener) {
      document.addEventListener('fullscreenchange', this.quitFullscreen)
      document.addEventListener('mozfullscreenchange', this.quitFullscreen)
      document.addEventListener('MSFullscreenChange', this.quitFullscreen)
      document.addEventListener('webkitfullscreenchange', this.quitFullscreen)
    }

    if (this.darkMode) {
      this.toggleDark()
    }

    document.addEventListener('click', function (e) {
      that.$bus.$emit('baseLayoutClicked', e)
    })

    this.$bus.$on('projectUpdated', (project) => {
      this.projectSaved(project)
    })

    this.$bus.$on('projectDeleted', (project) => {
      this.projectDeleted(project)
    })

    this.$bus.$on('sprintSaved', (sprint) => {
      this.sprintSaved(sprint, false)
    })

    this.$bus.$on('sprintDeleted', (sprint) => {
      this.sprintDeleted(sprint, false)
    })

    this.$bus.$on('openInvitationDialog', () => {
      this.editMember()
    })
  },
  methods: {
    languageChanged(lang) {
      this.lang = lang
    },
    async loadProjects(visible) {
      if (!visible || this.loaded || this.loadingProjects) return
      this.loadingProjects = true
      try {
        const { data } = await projectApi.search({ archived: false, pageSize: 100 }, { timeout: 10000 })
        this.projects = data.results
        this.loaded = true
      } catch {
        // 请求失败时再次展开可重试。
      } finally {
        this.loadingProjects = false
      }
    },
    async selectProject(projectId) {
      const request = ++this.projectRequest
      this.projectId = projectId
      this.currentProject = {}
      this.loading = true
      // 每次进入都重新确认权限，与项目详情并行。页面组件共享同一请求。
      enterProjectIdentity(projectId).catch(() => {})
      try {
        const project = takeProjectEntry(this.currentUser.id, projectId)
          ?? (await projectApi.getById(projectId, { timeout: 10000 })).data
        if (request !== this.projectRequest || this.$route.params.projectId !== String(project.id)) return
        this.currentProject = project
        this.caclSprintsStatus()
        this.caclProjectMemberRole()
        this.$store.set('project', this.currentProject)
        if (project.sprints?.some(s => s.id === this.sprintId && !s.backlog)) this.selectSprint(this.sprintId)
      } catch (err) {
        if (request === this.projectRequest && err?.status !== 401) this.$router.replace({ name: 'MyProjects' })
      } finally {
        if (request === this.projectRequest) this.loading = false
      }
    },
    selectSprint(sprintId) {
      this.sprintId = sprintId
      this.currentSprint = this.currentProject.sprints.find((sprint) => sprint.id === this.sprintId)
      this.miniMode = false
      this.saveCurrentBoard()
    },
    projectChanged(selectedProjectId) {
      if (selectedProjectId === 'newProject') {
        this.newProject()
      } else if (selectedProjectId === 'allMyProjects') {
        this.$router.push({
          name: 'MyProjects'
        })
      } else if (this.projectId != selectedProjectId) {
        this.$router.push('/projects/'+selectedProjectId)
      }
    },
    projectDeleted(deletedProject) {
      let index = this.projects.findIndex((project) => project.id === deletedProject.id)

      if (index >= 0) {
        this.projects.splice(index, 1)
      }

      if (deletedProject.id === this.currentProject?.id) {
        this.resetCurrentProject()
        this.resetCurrentSprint()
        this.deleteCurrentBoard()

        if (this.showingBoard) {
          this.$router.push({
            name: 'MyProjects'
          })
        }
      }
    },
    deleteCurrentBoard() {
      let lastBoardRecordOnlyName = 'lastBoard-' + this.currentUser.id
      this.$store.remove(lastBoardRecordOnlyName)
    },
    saveCurrentBoard() {
      let currentBoard = {
        sprintId: this.sprintId,
        projectId: this.projectId
      }
      let lastBoardRecordOnlyName = 'lastBoard-' + this.currentUser.id
      this.$store.set(lastBoardRecordOnlyName, currentBoard)
      this.cacheProjectLastSprint()
    },
    cacheProjectLastSprint() {
      let key = `u-${this.currentUser.id}-p-${this.projectId}-s`
      this.$store.set(key, this.sprintId)
    },
    resetCurrentProject() {
      this.projectRequest++
      this.loading = false
      this.projectId = null
      this.currentProject = {}
    },
    resetCurrentSprint() {
      this.currentSprint = {}
      this.sprintId = null
    },
    sprintChanged(sprintIndex, refreshBoard = true) {
      if (sprintIndex === 'newSprint') {
        this.newSprint()
      } else if (sprintIndex == 'viewProjectSprints') {
        this.$router.push({
          name: 'SprintList',
          params: { projectId: this.projectId }
        })
      } else if (sprintIndex === 0 || sprintIndex) {
        this.currentSprint = this.currentProject.sprints[sprintIndex]
        this.sprintId = this.currentSprint.id
        this.$refs.issueFilter?.clearFilter()

        if (refreshBoard) {
          this.refreshBoard()
        }
      }
    },
    caclProjectMemberRole() {
      if (this.currentProject && this.currentProject.projectMembers) {
        let projectMember = this.currentProject.projectMembers.find((member) => member.user.id == this.currentUser.id)
        if (['OWNER','MANAGER','DEVELOPER'].includes(projectMember?.role)) {
          this.currentProject.isDeveloper = true
        } else {
          this.currentProject.isDeveloper = false
        }
      }
    },
    caclSprintsStatus() {
      if (this.currentProject && this.currentProject.sprints) {
        this.currentProject.sprints.forEach((sprint) => {
          utils.formatAndCaclSprintStatus(sprint)
        })
      }
    },
    refreshBoard() {
      this.saveCurrentBoard()

      this.$router.push({
        name: 'Board',
        params: { projectId: this.projectId, sprintId: this.sprintId }
      })
    },
    filterChanged() {
      this.$bus.$emit('boardFilterChanged', this.filter)
    },
    showIssueFinder() {
      this.issueFinderVisible = true
    },
    issueSelected(issue) {
      this.issueFinderVisible = false
      const base = '/projects/' + this.currentProject.id
      if (issue.type === 'REQUIREMENT') this.$router.push(base + '/requirements/' + issue.id)
      else this.$router.push({ path: this.$route.path.startsWith(base + '/') ? this.$route.path : base + '/board', query: { ...this.$route.query, task: issue.id } })
    },
    issueFinderBlur() {
      this.editingIssue = {}
      this.issueFinderVisible = false
    },
    issueDialogClosed() {
      this.editingIssue = {}
    },
    userDropCommand(command) {
      if(command==='dark'){this.darkMode=!this.darkMode;this.toggleDark();return}
      if (command == 'UserInfo') {
        this.userInfoDialogVisible = true
      } else if (command == 'AdminConsole') {
        // Open the Admin Console in a new tab or window
        window.open('/admin/', '_blank')
      } else {
        this.$router.push({ name: command })
      }
    },
    changeTheme(command) {
      if (command === 'toggleMiniMode') {
        this.toggleMiniMode()
        return
      }

      userApi.updatePreference({ theme: command }).then((res) => {
        this.$store.set('user', res.data)
        this.currentUser = res.data
        this.$bus.$emit('themeChanged', res.data.preference)
      })
    },
    toggleDark() {
      this.$store.set('darkMode', this.darkMode)
      if (this.darkMode) {
        document.querySelector('html').classList.add('dark')
      } else {
        document.querySelector('html').classList.remove('dark')
      }
    },
    toggleMiniMode() {
      this.miniMode = !this.miniMode
      this.$bus.$emit('miniModeChanged', this.miniMode)
    },
    operatingCommand(command) {
      if (command == 'newProject') {
        this.newProject()
      } else if (command == 'newSprint') {
        this.newSprint()
      } else if (command == 'updateProject') {
        this.editProject = this.currentProject
        this.updateProject()
      } else if (command == 'updateSprint') {
        if (this.sprintId) {
          this.editSprint = this.currentSprint
          this.updateSprint()
        }
      } else if (command == 'viewBurnDown') {
        if (this.sprintId != null) {
          this.$router.push({
            name: 'BurndownChart',
            params: { projectId: this.projectId, sprintId: this.sprintId }
          })
        }
      } else if (command == 'viewProjectDetails') {
        this.$router.push({
          name: 'ProjectDetails',
          params: { projectId: this.projectId }
        })
      } else {
        this.$router.push({
          name: command,
          params: { projectId: this.projectId }
        })
      }
    },
    newProject() {
      this.editProject = {}
      this.projectDialogVisible = true
    },
    updateProject() {
      this.projectDialogVisible = true
    },
    projectFormClosed() {
      this.projectDialogVisible = false
    },
    projectSaved(savedProject) {
      console.log('project updated', savedProject)
      let index = this.projects.findIndex((project) => project.id === savedProject.id)

      if (index >= 0) {
        this.projects.splice(index, 1, savedProject)
      } else {
        this.projects.unshift(savedProject)
        // If it's a new project, then swith to the board of it
        if (savedProject.isNew) {
          this.projectChanged(savedProject.id)
        }
      }

      // current project updated, refresh the project avatar and name
      if (this.currentProject.id === savedProject.id) {
        this.currentProject.avatar = savedProject.avatar
        this.currentProject.name = savedProject.name
      }
    },
    newSprint() {
      this.editSprint = {}
      this.sprintId = null
      this.editSprintDialogVisible = true
    },
    updateSprint() {
      this.editSprintDialogVisible = true
    },
    sprintFormClosed() {
      this.editSprintDialogVisible = false
    },
    sprintSaved(savedSprint, refreshBoard = true) {
      this.sprintId = savedSprint.id
      this.editSprintDialogVisible = false
      this.currentSprint = savedSprint
      utils.formatAndCaclSprintStatus(savedSprint)

      let index = this.currentProject.sprints.findIndex((sprint) => sprint.id === savedSprint.id)

      if (index >= 0) {
        this.currentProject.sprints.splice(index, 1, savedSprint)
      } else {
        this.currentProject.sprints.unshift(savedSprint)
        if (refreshBoard) {
          this.refreshBoard()
        }
      }
    },
    sprintDeleted(deletedSprint, refreshBoard = true) {
      let index = this.currentProject.sprints.findIndex((sprint) => sprint.id === deletedSprint.id)
      this.currentProject.sprints.splice(index, 1)
      // Current sprint deleted, switch to the previous sprint
      this.sprintChanged(index, refreshBoard)
    },
    editMember() {
      this.editMemberDrawerVisible = true
    },
    drawerClosed() {
      this.editMemberDrawerVisible = false
      window.dispatchEvent(new Event('members-edited'))
    },
    userInfoClosed() {
      this.userInfoDialogVisible = false
    },
    userInfoUpdated(newUserInfo) {
      this.$store.set('user', newUserInfo)
      this.currentUser = newUserInfo
    },
    toggleFullscreen() {
      utils.toggleFullscreen(document.documentElement)
      this.boardInFullscreen = !this.boardInFullscreen
    },
    quitFullscreen() {
      if (!document.webkitIsFullScreen && !document.mozFullScreen && !document.msFullscreenElement) {
        this.boardInFullscreen = false
      }
    }
  }
}
</script>

<style lang="less">
.community-popover-container {
  padding: 12px;
  font-size: 12px;
  right: 12px !important;
  color: #999999;

  &.wechat {
    flex-direction: column;
    text-align: center;

    .wechat-qr-img {
      width: 180px;
      height: 180px;
    }
  }

  &.discord {
    display: flex;
    flex-direction: row;
    align-items: center;

    .discord-icon {
      width: 20px;
      margin-right: 10px;
    }
  }
}

.them-menu-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  min-width: 110px;

  &.active {
    color: var(--el-color-primary);
    font-weight: 500;
  }
}

.header-more-menu-popup {
  hr {
    border: 0.5px solid #eee;
  }
}

.header-project-dropdown-list {
  li:last-of-type {
    height: 40px;
  }
}
</style>

<style lang="less" scoped>
.base-layout-container {
  height: 100vh;

  .layout-header {
    height: auto !important;
    padding: 3px 12px;
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    justify-content: space-between;
    background-color: #ffffff;

    @media only screen and (max-width: 500px) {
      justify-content: center;
    }

    .logo-container {
      min-width: 180px;
      .logo {
        display: block;
        height: 34px;
        width: auto;
        margin: 4px 20px 4px 0;
      }
    }

    .select-project,
    .select-sprint {
      height: 20px;
      line-height: 20px;
      margin-right: 20px;
      padding: 5px 10px;
      white-space: nowrap;

      .el-icon {
        margin-left: 5px;
      }
    }

    .current-project-name,
    .current-sprint-name {
      max-width: 200px;
      text-overflow: ellipsis;
      overflow: hidden;
      white-space: nowrap;
    }

    .right-links {
      display: flex;
      align-items: center;

      .el-divider {
        margin: 0 12px;
      }

      .github-badge {
        display: flex;
        align-items: center;
        margin-right: 20px;

        img {
          width: 20px;
          height: 20px;
        }
      }

      .create-new-icon {
        font-size: 20px;
      }

      .icon-filter {
        width: 16px;
        height: 16px;

        &.active {
          color: var(--el-color-primary);
        }
      }

      .project-member-count {
        .member-count {
          margin-left: 3px;
          font-size: 14px;
        }

        .project-members-icon {
          height: 16px;
          width: 16px;
        }
      }

      .current-user-info {
        .user-name {
          margin-left: 8px;
          line-height: 12px;
        }
      }
    }
  }

  .layout-body {
    padding: 0px;

    .empty-project-list-placeholder {
      min-height: 200px;
      height: 80vh;
    }
  }
}

.header-project-dropdown-list,
.header-sprint-dropdown-list {
  max-height: 70vh;
  min-width: 150px;
  max-width: 260px;

  &.wider {
    min-width: 230px;
  }

  .dropdown-item-selected {
    color: var(--el-color-primary);
    font-weight: 700;
  }
}

.project-option-wrapper {
  padding: 6px 0;
  width: 100%;

  display: flex;
  place-items: center;

  .project-name {
    text-overflow: ellipsis;
    overflow: hidden;
    font-weight: 500;

    &::-webkit-scrollbar {
      display: none;
    }
  }
}
.sprint-option-wrapper {
  padding: 4px 0;
  width: 100%;

  .sprint-name-row {
    display: flex;
    align-items: center;
    padding-bottom: 4px;

    .sprint-name {
      text-overflow: ellipsis;
      overflow: hidden;
      font-weight: 500;
    }
  }

  .sprint-option-name {
    line-height: 1;
    padding-top: 4px;
    font-weight: 500;
  }

  .form-field-tip {
    font-size: 11px;
    margin: 0;
  }

  .sprint-date-range-row {
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
}

.selector {
  padding: 5px;
  margin: 0 5px;
  border-radius: 5px;
  cursor: pointer;
  display: flex;
  align-items: center;

  &:hover {
    background-color: #e7f5f3;
    color: var(--el-color-primary);
  }
}
</style>
