<template>
<div class="board-page">
  <div class="board-head">
    <h2>团队看板</h2>
    <el-select v-if="available.length" v-model="sprintId" style="width:185px" placeholder="选择迭代" @change="id=>$router.push({name:'Board',params:{projectId,sprintId:id}})">
      <el-option v-for="s in available" :key="s.id" :value="s.id" :label="s.name"/>
    </el-select>
    <span v-if="sprint.startDateFormatted" class="range">{{sprint.startDateFormatted}} 至 {{sprint.endDateFormatted}}</span>
    <span style="flex:1"></span>
    <el-dropdown v-if="available.length" trigger="click" @command="viewMode"><el-button text icon="Setting">显示</el-button>
    <template #dropdown><el-dropdown-menu><el-dropdown-item command="classic">经典</el-dropdown-item><el-dropdown-item command="clean">简洁</el-dropdown-item><el-dropdown-item command="sticky-note">便签</el-dropdown-item><el-dropdown-item divided command="mini">切换紧凑显示</el-dropdown-item><el-dropdown-item command="screen">切换全屏</el-dropdown-item></el-dropdown-menu></template>
    </el-dropdown>
    <el-button v-if="actions.canCreate && sprint.id" icon="Plus" @click="addBug">报缺陷</el-button>
    <el-button v-if="actions.canCreate && sprint.id" type="primary" icon="Plus" @click="addTask">新建任务</el-button>
  </div>
  <el-empty v-if="!available.length&&!loading" description="项目还没有迭代">
    <el-button v-if="project.isDeveloper" type="primary" @click="$router.push({name:'SprintList',query:{create:'1'}})">新建迭代</el-button>
  </el-empty>
  <div class="delivery-board-bar" v-if="sprint.id">
    <el-button size="small" :type="quick.length || query || filter ? 'default' : 'primary'" @click="clearFilters">全部</el-button>
    <el-checkbox-group size="small" v-model="quick" @change="initIssues">
      <el-checkbox-button value="mine">只看我的</el-checkbox-button>
      <el-checkbox-button value="blocked">阻塞中</el-checkbox-button>
      <el-checkbox-button value="urgent">紧急</el-checkbox-button>
    </el-checkbox-group>
    <BoardFilter ref="filters" v-model="advanced" :project="project" :stages="issueGroups" @change="filterIssues"/>
    <el-input size="small" style="width:178px" placeholder="搜索卡号或标题" prefix-icon="Search" clearable v-model="query" @input="initIssues"/>
  </div>
  <div :class="`big-board-body ${boardTheme}`" v-loading="loading">
    <draggable
      v-if="issueGroups?.length"
      v-model="issueGroups"
      class="issue-group-draggable-box"
      :disabled="true"
      ghost-class="drop-target-ghost-class"
      animation="200"
      delay="200"
      delayOnTouchOnly="true"
      group="issueGroup"
      @start="drag = true"
      item-key="id"
      @end="groupMoveEnding">
      <template #item="{ element, index }">
        <div :class="`issue-group-column ${element.justModified ? 'blinking-group' : ''}`">
          <div class="column-header">
            <div class="flex flex-grow justify-between">
              <div class="column-title-container">
                <div class="column-title">{{ element.label }}</div>
                <span v-if="element.status == 'DONE'" class="iconfont icon-check"></span>
                <div
                  class="issue-count"
                  :title="
                    $t('board.group.issueCount', {
                      issueCount: issuesOnBoard[index]?.issues?.length || 0
                    })
                  ">
                  {{ issuesOnBoard[index]?.issues?.length || 0 }}
                </div>
                <span v-if="blockedCount(index)" style="color:var(--el-color-danger);font-size:12px;margin-left:12px">阻塞 {{ blockedCount(index) }}</span>
              </div>
            </div>
            <div class="column-icons" v-if="actions.canCreate">
              <el-icon v-if="element.stage==='TODO'"
                class="issue-group-action"
                :title="$t('board.group.newIssue')"
                @click.stop="addTask">
                <Plus />
              </el-icon>
              <el-dropdown size="default" trigger="click">
                <el-icon class="issue-group-action"><MoreFilled :title="$t('common.more')" /></el-icon>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      :icon="element.miniMode ? 'FolderOpened' : 'Folder'"
                      @click.native="toggleMiniMode(element, index, !element.miniMode)">
                      {{ element.miniMode ? $t('board.group.expandAll') : $t('board.group.collapseAll') }}
                    </el-dropdown-item>
                    <el-dropdown-item>
                      <el-dropdown placement="right-start">
                        <div class="submenu-row">
                          <div class="flex">
                            <el-icon><Sort /></el-icon>{{ $t('board.group.sortBy') }}
                          </div>
                          <el-icon class="suffix-icon"><CaretRight /></el-icon>
                        </div>
                        <template #dropdown>
                          <el-dropdown-menu>
                            <el-dropdown-item
                              v-for="sortType in Object.keys(dict.issueSortTypes).filter(k=>k!=='STORY_POINT')"
                              :key="sortType"
                              @click.native="sortIssues(index, sortType)">
                              {{ $t(`issueSortTypes.${sortType}`) }}
                            </el-dropdown-item>
                          </el-dropdown-menu>
                        </template>
                      </el-dropdown>
                    </el-dropdown-item>
                    <el-dropdown-item>
                      <el-dropdown placement="right-start">
                        <div class="submenu-row">
                          <div class="flex">
                            <el-icon><Right /></el-icon>{{ $t('board.group.moveAll') }}
                          </div>
                          <el-icon class="suffix-icon"><CaretRight /></el-icon>
                        </div>
                        <template #dropdown>
                          <el-dropdown-menu>
                            <el-dropdown-item
                              v-for="targetSprint in project.sprints"
                              :key="targetSprint.id"
                              :disabled="targetSprint.id === sprint.id"
                              @click.native="moveAllIssues(index, targetSprint)">
                              {{ targetSprint.name }}
                            </el-dropdown-item>
                          </el-dropdown-menu>
                        </template>
                      </el-dropdown>
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="!element.builtIn"
                      icon="Delete"
                      @click.native="deleteIssueGroup(element, index)">
                      {{ $t('common.delete') }}
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </div>
          <div class="issue-card-list">
            <draggable
              v-if="issuesOnBoard[index]"
              v-model="issuesOnBoard[index].issues"
              :id="element.id"
              class="issue-draggable-box"
              group="issue"
              draggable=".issue-card-wrapper"
              ghost-class="drop-target-ghost-class"
              animation="200"
              delay="50"
              delayOnTouchOnly="true"
              @change="changeIssueGroup"
              @start="drag = true"
              item-key="id"
              @end="issueMoveEnding">
              <template #item="{ element, index }">
                <div :class="`issue-card-wrapper ${element.justModified ? 'blinking' : ''}`">
                  <issue-card
                    :tiered="actions.tiered !== false"
                    :issueDetails="element"
                    :project="project"
                    @updateIssue="issueUpdated"
                    @deleteIssue="issueDeleted"
                    @issueCloned="issueCloned"
                    @issueLinked="issueLinked"
                    @issueUnlinked="issueUnlinked"></issue-card>
                </div>
              </template>
              <template #footer>
                <issue-fast-edit
                  v-if="fastIssueEditorVisibilities[index]?.visible"
                  :issue="issue"
                  :projectId="projectId"
                  id="issue-fast-edit-form"
                  @confirm="newIssueCreated"
                  @close="closeAllFastIssueEditor"></issue-fast-edit>
              </template>
            </draggable>
          </div>
        </div>
      </template>
    </draggable>
    <issue-group-edit
      v-if="issueGroupEditVisible"
      :originalIssueGroup="originalIssueGroup"
      :originalProject="project"
      :issuesOnBoard="editingGroupIssues"
      @issueGroupEditClosed="issueGroupEditClosed"
      @issueGroupSaved="issueGroupSaved"
      @issueGroupDeleted="issueGroupDeleted">
    </issue-group-edit>
    <issue-edit
      v-if="editingIssueId||newCard" :issue="newCard" :initialAction="nextAction"
      :editIssueId="editingIssueId"
      :projectId="projectId"
      @issueFormClosed="issueDialogClosed"
      @onIssueUpdated="issueUpdated"
      @onIssueDeleted="issueDeleted"
      @onIssueLinked="issueLinked"
      @onIssueUnlinked="issueUnlinked" />
  </div></div>
</template>
<script>
import BoardFilter from '@/components/issue/IssueFilter.vue'
import {get} from '@/api/http'
import { sprintApi } from '@/api/sprint.js'
import { projectApi } from '@/api/project.js'
import { issueGroupApi } from '@/api/issueGroup.js'
import { issueApi } from '@/api/issue'
import utils from '../utils/util'
import ReconnectingWebSocket from 'reconnecting-websocket'
import { ElMessage, ElMessageBox } from 'element-plus'
import dayjs from 'dayjs'
import IssueCard from '@/components/issue/IssueCard.vue'
import IssueFastEdit from '@/components/issue/IssueFastEdit.vue'
import IssueGroupEdit from '@/components/issue/IssueGroupEdit.vue'
import IssueEdit from '@/components/issue/IssueEdit.vue'
import draggable from 'vuedraggable'
import dict from '@/locales/zh-cn/dict.json'
import '@/styles/board.less'

export default {
  name: 'Board',
  components: {
    BoardFilter, IssueCard,
    IssueFastEdit,
    IssueGroupEdit,
    IssueEdit,
    draggable
  },
  inject: ['reload'],
  data() {
    return {
      dict: dict,
      boardTheme: 'classic',
      currentUser: this.$store.get('user'),
      isInMobile: utils.isInMobile(),
      project: {},
      actions: {},
      projectId: null,
      sprint: {
        issues: []
      },
      originalIssueGroup: {},
      sprintId: null,
      issue: {},
      issueGroup: {},
      fastIssueEditorVisibilities: [],
      issueFastEditing: false,
      issueGroups: [],
      issuesOnBoard: [],
      issueGroupEditVisible: false,
      editingGroupIssues: [],
      groupIndex: 0,
      webSocketUrl: import.meta.env.VITE_WEBSOCKET_URL,
      allIssues: [],
      filter: null,
      rsocket: null,teams:[],quick:[],query:"",
      loading: false,
      editingIssueId:null,newCard:null,nextAction:'',compact:false,disposed:false,advanced:{types:[],priorities:[],assignees:[],tags:[],dueTimePast:false}
    }
  },
  computed:{available(){return (this.project.sprints||[]).filter(s=>!s.backlog)}},
  created() {
    this.boardTheme = this.$store.get("boardTheme") || this.currentUser.preference?.theme || 'clean'
    window.addEventListener('beforeunload', this.closeSocket)
    window.addEventListener('delivery-updated', this.loadSprintById)
  },
  mounted() {
    this.$bus.$on('projectMemberUpdate',this.updateMembers)
    this.init()
  },
  unmounted() {
    this.disposed=true;this.$bus.$off('projectMemberUpdate',this.updateMembers)
    window.removeEventListener('beforeunload', this.closeSocket)
    window.removeEventListener('delivery-updated', this.loadSprintById)
    this.closeSocket()
  },
  beforeDestroy() {
    console.log('Board destorying...')
    this.closeSocket()
  },
  methods: {
    updateMembers(members){this.project.projectMembers=members;this.calculateRole()},
    viewMode(key){
      if(key==='screen'){if(document.fullscreenElement)document.exitFullscreen();else document.documentElement.requestFullscreen();return}
      if(key==='mini'){this.compact=!this.compact;this.issueGroups.forEach((group,i)=>this.toggleMiniMode(group,i,this.compact));return}
      this.boardTheme=key
      this.$store.set('boardTheme',key)
    },
    addBug(){this.newCard={type:'BUG',severity:'NORMAL',projectId:this.projectId,priority:'NORMAL',sprint:{id:this.sprintId},tags:[],files:[]}},
    addTask(){this.newCard={type:'TASK',projectId:this.projectId,priority:'NORMAL',sprint:{id:this.sprintId},tags:[],files:[]}},
    init() {
      this.projectId=this.$route.params.projectId
      this.sprintId=this.$route.params.sprintId
      this.loadProject(true)
    },
    loadProject(loadSprintAsWell) {
      if(this.projectId) get('/api/projects/'+this.projectId+'/teams').then(({data})=>{this.actions=data.actions;this.teams=data.teams;this.project.teams=this.teams})
      if (this.projectId) {
        this.loading = true

        projectApi.getById(this.projectId).then((res) => {
          this.project = res.data; this.project.teams=this.teams
          this.calculateRole()

          if(this.disposed)return
          const selected=this.available.find(s=>s.id===this.sprintId)||utils.getLastViewedOrDefaultSprint(this.currentUser.id,this.project)
          if(!selected){this.loading=false;this.sprintId=null;return}
          if(this.sprintId!==selected.id){this.$router.replace({name:'Board',params:{projectId:this.projectId,sprintId:selected.id}});return}
          this.$store.set('lastBoard-'+this.currentUser.id,{projectId:this.projectId,sprintId:this.sprintId})
          this.$store.set('u-'+this.currentUser.id+'-p-'+this.projectId+'-s',this.sprintId)
          this.loadSprintAndInit(loadSprintAsWell)
        }).catch(()=>{this.loading=false})
      }
    },
    loadSprintAndInit(loadSprintAsWell) {
      if (this.sprintId && loadSprintAsWell) {
        this.loadSprintById()
        this.initWebSocket()
      } else {
        this.loading = false
      }

      this.issueGroups = this.project.issueGroups

      if (!this.issueFastEditing) {
        this.initFastIssueEditorVisibilities()
      }

      // Blink group if needed
      if (this.justModifiedGroupId) {
        this.blinkGroup(this.justModifiedGroupId)
      }
    },
    loadSprintById() {
      if(this.disposed||!this.sprintId||this.sprintId==="default")return
      this.loading = true
      sprintApi.getById(this.sprintId).then((res) => {
        this.sprint = res.data;this.sprint.issues ||= []

        // Format sprint dates
        if (this.sprint.startDate) {
          this.sprint.startDateFormatted = dayjs(this.sprint.startDate).format('YYYY-MM-DD')
        }
        if (this.sprint.endDate) {
          this.sprint.endDateFormatted = dayjs(this.sprint.endDate).format('YYYY-MM-DD')
        }

        // Cache the original sprint issue list for when filter is cleared
        this.allIssues = this.sprint.issues

        this.initIssues()

        if (this.filter) {
          this.filterIssues(this.filter)
        }

        // Blink issue if needed
        if (this.justModifiedIssueId) {
          this.blinkIssue(this.justModifiedIssueId)
        }

        // Blink group if needed
        if (this.justModifiedGroupId) {
          this.blinkGroup(this.justModifiedGroupId)
        }

        this.loading = false
      })
    },
    clearFilters() {
      this.quick = []
      this.query = ''
      this.$refs.filters.resetFilter()
    },
    filterIssues(issueFilter) {
      if (issueFilter && Object.values(issueFilter).some(v => Array.isArray(v) ? v.length : !!v)) {
        this.sprint.issues = this.allIssues.filter((issue) => {
          if (issueFilter.teamId && issueFilter.teamId !== issue.teamId) return false
          if (issueFilter.stage && issueFilter.stage !== issue.issueGroup?.stage) return false
          if (issueFilter.releaseId && !issue.releaseIds?.includes(issueFilter.releaseId)) return false
          let typeMatch = true
          let priorityMatch = true
          let assigneeMatch = true
          let dueTimePastMatch = true
          let tagMatch = true

          if (issueFilter.dueTimePast) {
            dueTimePastMatch = issue.dueTimePast
          }

          if (issueFilter.types.length) {
            typeMatch = issueFilter.types.includes(issue.type)
          }

          if (issueFilter.priorities.length) {
            priorityMatch = issueFilter.priorities.includes(issue.priority === 'TRIVIAL' ? 'LOW' : issue.priority)
          }

          if (issueFilter.assignees.length) {
            assigneeMatch = issueFilter.assignees.some((assginee) => issue.owner?.id === assginee.id)
          }

          if (issueFilter.tags.length) {
            tagMatch = issueFilter.tags.some((filterTag) => issue.tags.some((issueTag) => issueTag.id === filterTag.id))
          }

          return typeMatch && priorityMatch && assigneeMatch && dueTimePastMatch && tagMatch
        })
        this.filter = issueFilter
      } else {
        this.sprint.issues = this.allIssues
        this.filter = null
      }

      this.initIssues()
    },
    calculateRole() {
      this.project.isDeveloper = false
      this.project.isOwner = this.project.owner?.id == this.currentUser.id
      let projectMember = this.project.projectMembers.filter((member) => member.user.id == this.currentUser.id)[0]
      if (['OWNER','MANAGER','DEVELOPER'].includes(projectMember.role)) {
        this.project.isDeveloper = true
      }
    },
    initFastIssueEditorVisibilities() {
      this.fastIssueEditorVisibilities = []
      this.issueGroups.forEach((group) => {
        let groupVisible = {
          id: group.id,
          visible: false
        }
        this.fastIssueEditorVisibilities.push(groupVisible)
      })
    },
    blockedCount(index) {
      return this.issuesOnBoard[index]?.issues?.filter(i => i.blocked).length || 0
    },
    initIssues() {
      this.issuesOnBoard = []

      this.sprint.issues.forEach((issue) => {
        this.formatIssue(issue)
      })

      this.issueGroups.forEach((issueGroup) => {
        if (this.sprint.issues != null) {
          let issues = this.sprint.issues.filter((issue) => issue.issueGroup && issue.issueGroup.id === issueGroup.id
             && (!this.quick.includes('mine')||issue.owner?.id===this.currentUser.id)
             && (!this.quick.includes('blocked')||issue.blocked)
             && (!this.quick.includes('urgent')||issue.priority==='CRITICAL')
             && (issue.code+' '+issue.name).toLowerCase().includes(this.query.toLowerCase()))
          this.issuesOnBoard.push({
            id: issueGroup.id,
            issues: issues
          })
        }
      })
    },
    findColumn(groupId) {
      const column = this.issuesOnBoard.find((group) => group.id === groupId)
      if (column) {
        return column.issues
      } else {
        console.warn('Issue group not found on board:', groupId)
        return []
      }
    },
    insertIssueIntoColumn(sourceIssue, clonedIssue) {
      const columnIssues = this.findColumn(sourceIssue.issueGroup.id)
      const issueIndex = columnIssues.findIndex((i) => i.id === sourceIssue.id)
      if (issueIndex >= 0) {
        // Insert right after the source issue
        columnIssues.splice(issueIndex + 1, 0, clonedIssue)
      } else {
        // Otherwise append to the bottom
        columnIssues.push(clonedIssue)
      }
    },
    appendIssueIntoColumn(issue) {
      const columnIssues = this.findColumn(issue.issueGroup.id)
      if (columnIssues) {
        columnIssues.push(issue)
      } else {
        console.warn('Issue group not found on board to append:', issue.issueGroup.id)
      }
    },
    replaceIssueInColumn(issue) {
      const columnIssues = this.findColumn(issue.issueGroup.id)
      const issueIndex = columnIssues.findIndex((i) => i.id === issue.id)
      if (issueIndex >= 0) {
        columnIssues.splice(issueIndex, 1, issue)
      } else {
        console.warn('Issue not found on board to refresh:', issue)
      }
    },
    deleteIssueFromColumn(issue) {
      const columnIssues = this.findColumn(issue.issueGroup.id)
      const issueIndex = columnIssues.findIndex((i) => i.id === issue.id)
      if (issueIndex >= 0) {
        columnIssues.splice(issueIndex, 1)
      } else {
        console.warn('Issue not found on board for deletion:', issue)
      }
    },
    formatIssue(issue) {
      if (issue.dueTime) {
        issue.dueTimeFormatted = dayjs(issue.dueTime).format('YYYY-MM-DD  HH:mm')
      } else {
        issue.dueTimeFormatted = ''
      }

      utils.formatCreateUpdateTime(issue)
      this.calcDueTimeStatus(issue)

      return issue
    },
    calcDueTimeStatus(issue) {
      issue.dueTimeAlmost = false
      issue.dueTimePast = false

      if (issue.issueGroup?.status != 'DONE' && issue.dueTime) {
        let dueTime = dayjs(issue.dueTime)
        let now = dayjs()

        if (dueTime.isBefore(now)) {
          issue.dueTimePast = true
        } else if (dueTime.isBefore(now.add(1, 'day'))) {
          issue.dueTimeAlmost = true
        }
      }
      return issue
    },
    closeSocket() {
      clearInterval(this.heartbeat)
      if (this.rsocket) {
        this.rsocket.close()
        console.log('Closing WebSocket connection...')
      }
    },
    newFastIssue(groupIndex, issueGroup) {
      this.closeAllFastIssueEditor()
      this.issue.issueGroup = issueGroup
      this.issue.type = 'TASK'
      this.issue.sprint = this.sprint
      this.issue.files = []
      this.issue.seq = this.issuesOnBoard[groupIndex].issues.length
      if (this.sprintId && this.projectId) {
        this.issue.sprint = { id: this.sprintId }
        let index = utils.indexInArray(this.issueGroups, issueGroup.id)
        if (index >= 0) {
          this.fastIssueEditorVisibilities[index].visible = true
          this.issueFastEditing = true

          this.$nextTick(() => {
            this.scrollToFastIssueForm()
          })
        }
      }
    },
    scrollToFastIssueForm: function () {
      document.querySelector('#issue-fast-edit-form .create-issue-btn').scrollIntoView()
    },
    newIssueCreated(issue) {
      if (this.sprint.issues == null) {
        this.sprint.issues = []
      }
      this.appendIssueIntoColumn(issue)
      this.allIssues.push(issue)
      this.issue = {}
      this.closeAllFastIssueEditor()
    },
    closeAllFastIssueEditor() {
      this.fastIssueEditorVisibilities.forEach((groupVisible) => {
        groupVisible.visible = false
      })
      this.issueFastEditing = false
    },
    changeIssueGroup(evt) {
      if (evt.added) {
        this.issue = evt.added.element
        this.issue.seq = evt.added.newIndex
        this.issue.sprint = { id: this.sprintId }
      } else if (evt.moved) {
        this.issue = evt.moved.element
        this.issue.seq = evt.moved.newIndex
        this.issue.sprint = { id: this.sprintId }
      }
    },
    sortIssues(groupIndex, sortType) {
      let issues = this.issuesOnBoard[groupIndex].issues

      let result = 0
      const priorityOrders = ['CRITICAL', 'MAJOR', 'NORMAL', 'LOW', 'TRIVIAL']
      const issueTypeOrders = ['REQUIREMENT', 'TASK', 'BUG']

      issues.sort(function (issue1, issue2) {
        if (sortType == 'PRIORITY') {
          result = priorityOrders.indexOf(issue1.priority) - priorityOrders.indexOf(issue2.priority)
        } else if (sortType == 'TYPE') {
          result = issueTypeOrders.indexOf(issue1.type) - issueTypeOrders.indexOf(issue2.type)
        } else if (sortType == 'CREATED_TIME') {
          result = String(issue1.id).localeCompare(String(issue2.id))
        } else if (sortType == 'ASSIGNEE') {
          if (issue1.owner?.nickname && issue2.owner?.nickname) {
            result = (issue1.owner?.nickname || '').localeCompare(issue2.owner?.nickname || '')
          } else {
            result = (issue2.owner?.nickname || '').localeCompare(issue1.owner?.nickname || '')
          }
        }
        return result
      })

      this.updateIssuesSeq(groupIndex)
    },
    updateIssuesSeq(groupIndex) {
      if(this.quick.length||this.query||this.filter){this.loadSprintById();return}
      let issues = JSON.parse(JSON.stringify(this.issuesOnBoard[groupIndex].issues))
      let issueIds = issues.map((issue) => issue.id)
      issueApi
        .updateSeq(issueIds)
        .then(() => {
          this.loadSprintById()
        })
        .catch(() => {
          this.issuesOnBoard = issues
          this.initIssues()
        })
    },
    issueMoveEnding(evt) {
      this.drag = false
      let targetGroupIndex = this.issueGroups.findIndex((group) => group.id === evt.to.id)

      if (evt.to.id === evt.from.id && evt.oldIndex != evt.newIndex) {
        this.updateIssuesSeq(targetGroupIndex)
        this.issue = {}
      } else if (evt.to.id === evt.from.id && evt.oldIndex === evt.newIndex) {
        this.issue = {}
        return
      } else {
        let newGroup = this.issueGroups[targetGroupIndex]
        const card=this.issue
        const action=({ 'DEV-TEST':'delivery', 'TEST-DONE':'QA', 'TEST-DEV':'reject', 'DONE-DEV':'return' })[card.issueGroup.stage+'-'+newGroup.stage]
        this.issue={}
        if(action){this.nextAction=action;this.editingIssueId=card.id;this.initIssues();return}
        issueApi.move(card.id,newGroup.id,card.revision).catch(()=>{}).finally(this.loadSprintById)
      }
    },
    issueUpdated(updatedIssue) {
      this.formatIssue(updatedIssue)
      if (updatedIssue.sprint.id !== this.sprintId) {
        // If the issue is moved to another sprint, remove it from the current board
        this.deleteIssueFromColumn(updatedIssue)
      } else {
        const oldIssue = this.allIssues.find((issue) => issue.id === updatedIssue.id)
        if (oldIssue && oldIssue.issueGroup.id !== updatedIssue.issueGroup.id) {
          // If the issue is moved to another group, remove it from the old group and add to the new group
          this.deleteIssueFromColumn(oldIssue)
          this.appendIssueIntoColumn(updatedIssue)
        } else {
          // Otherwise just refresh the issue in place
          this.replaceIssueInColumn(updatedIssue)
        }

        // replace the old issue in allIssues as well
        let index = utils.indexInArray(this.allIssues, updatedIssue.id)
        if (index >= 0) {
          this.allIssues.splice(index, 1, updatedIssue)
        }
      }
    },
    issueDeleted(issue) {
      this.allIssues = this.allIssues.filter((i) => i.id !== issue.id)
      this.deleteIssueFromColumn(issue)
      ElMessage.success({ message: this.$t('board.msg.issueDeleted') })
    },
    issueCloned(sourceIssue, clonedIssue) {
      this.allIssues.push(clonedIssue)
      this.insertIssueIntoColumn(sourceIssue, clonedIssue)
      ElMessage.success({ message: this.$t('board.msg.issueCopied') })
    },
    issueLinked(sourceIssue, targetIssueId) {
      this.replaceIssueInColumn(sourceIssue)
      const targetIssue = this.sprint.issues.find((issue) => issue.id === targetIssueId)
      if (targetIssue) {
        targetIssue.linkedByIssues.push(sourceIssue)
        this.replaceIssueInColumn(targetIssue)
      } else {
        console.warn('Linked target issue is not in current sprint, ignored refreshing')
      }
    },
    issueUnlinked(sourceIssue, unlinkedIssue) {
      this.replaceIssueInColumn(sourceIssue)
      const targetIssue = this.sprint.issues.find((issue) => issue.id === unlinkedIssue.id)
      if (targetIssue) {
        targetIssue.linkedByIssues.filter((issue) => issue.id != sourceIssue.id)
        this.replaceIssueInColumn(targetIssue)
      } else {
        console.warn('Linked target issue is not in current sprint, will not refresh it')
      }
    },
    initWebSocket() {
      this.closeSocket(); if(this.disposed)return
      this.rsocket = new ReconnectingWebSocket(`${this.webSocketUrl}/${this.projectId}/${this.sprintId}`)
      console.log('Connecting to WebSocket...')

      this.rsocket.addEventListener('open', () => {
        this.loadSprintById();console.log(`WebSocket connected to ${this.rsocket.url}`)
      })

      this.rsocket.addEventListener('close', (e) => {
        console.log(`WebSocket closed from ${e.currentTarget.url}`)
      })

      this.rsocket.addEventListener('message', (e) => {
        console.log(`WebSocket message received: ${e.data}`)

        this.processSocketMsg(e)
      })

      this.heartbeat = setInterval(() => {
        if (this.rsocket && this.rsocket.readyState === WebSocket.OPEN) {
          this.rsocket.send(JSON.stringify({ type: 'PING' }))
        }
      }, 30000)
    },
    blinkIssue(issueId) {
      let index = utils.indexInArray(this.sprint.issues, issueId)

      if (index >= 0) {
        let modifiedIssue = this.sprint.issues[index]
        modifiedIssue.justModified = true
        this.sprint.issues.splice(index, 1, modifiedIssue)

        setTimeout(() => {
          modifiedIssue.justModified = false
          this.justModifiedIssueId = null
          this.sprint.issues.splice(index, 1, modifiedIssue)
        }, 5000)
      }
    },
    blinkGroup(groupId) {
      let index = utils.indexInArray(this.issueGroups, groupId)

      if (index >= 0) {
        let modifiedGroup = this.issueGroups[index]
        modifiedGroup.justModified = true
        this.issueGroups.splice(index, 1, modifiedGroup)

        setTimeout(() => {
          modifiedGroup.justModified = false
          this.justModifiedGroupId = null
          this.issueGroups.splice(index, 1, modifiedGroup)
        }, 5000)
      }
    },
    processSocketMsg(e) {
      if (e.isTrusted) {
        let socketMsg = JSON.parse(e.data); if(socketMsg.eventType==='DELIVERY'){this.loadSprintById();return}
        let nofityMsg = ''

        if (socketMsg.eventType == 'ISSUE_CHANGED') {
          let actionName = this.$t('eventActionTypes.' + socketMsg.actionType)

          nofityMsg = this.$t('board.msg.socketMsg.issueChanged', {
            nickname: socketMsg.updatedByUserNickname,
            action: actionName,
            code: socketMsg.sourceName
          })

          // Blink the changed issue card
          this.justModifiedIssueId = socketMsg.sourceId
        } else if (socketMsg.eventType == 'ISSUE_SEQ_CHANGED') {
          nofityMsg = this.$t('board.msg.socketMsg.issueSeqChanged', {
            nickname: socketMsg.updatedByUserNickname,
            group: socketMsg.sourceName
          })

          // Blink the changed group
          this.justModifiedGroupId = socketMsg.sourceId
        } else if (socketMsg.eventType == 'ISSUE_GROUP_CHANGED') {
          let actionName = this.$t('eventActionTypes.' + socketMsg.actionType)

          nofityMsg = this.$t('board.msg.socketMsg.groupChanged', {
            nickname: socketMsg.updatedByUserNickname,
            action: actionName,
            name: socketMsg.sourceName
          })

          // Blink the changed group
          this.justModifiedGroupId = socketMsg.sourceId
        } else if (socketMsg.eventType == 'ISSUE_GROUP_SEQ_CHANGED') {
          nofityMsg = this.$t('board.msg.socketMsg.groupSeqChanged', {
            nickname: socketMsg.updatedByUserNickname
          })
        }

        if (nofityMsg) {
          this.$notify({
            message: nofityMsg,
            dangerouslyUseHTMLString: false,
            customClass: 'board-notification',
            position: 'bottom-left',
            onClick: () => this.notificationClicked(socketMsg),
            duration: 5000
          })

          if (socketMsg.projectId) {
            this.loadProject(false)
          } else {
            this.loadSprintById()
          }
        }
      }
    },
    notificationClicked(socketMsg) {
      if (socketMsg.eventType == 'ISSUE_CHANGED' && socketMsg.actionType != 'DELETE' && socketMsg.sourceId) {
        this.editingIssueId = socketMsg.sourceId
      }
    },
    issueDialogClosed() {
      this.editingIssueId = null;this.nextAction="";this.newCard=null;this.loadSprintById()
    },
    editIssueGroup(issueGroup, index) {
      this.editingGroupIssues = this.issuesOnBoard[index].issues
      this.originalIssueGroup = issueGroup
      this.issueGroupEditVisible = true
    },
    toggleMiniMode(issueGroup, index, miniMode) {
      issueGroup.miniMode = miniMode

      this.issuesOnBoard[index].issues.forEach((issue) => {
        issue.miniMode = issueGroup.miniMode
      })
    },
    issueGroupEditClosed() {
      this.editingGroupIssues = []
      this.originalIssueGroup = {}
      this.issueGroupEditVisible = false
    },
    issueGroupSaved(newIssueGroup) {
      let index = utils.indexInArray(this.issueGroups, newIssueGroup.id)
      if (index >= 0) {
        this.issueGroups[index] = newIssueGroup
        this.issuesOnBoard[index].id = newIssueGroup.id
        this.issuesOnBoard[index].issues.forEach((issue) => {
          issue.issueGroup = newIssueGroup
        })
      } else {
        this.issueGroups.push(newIssueGroup)
        this.initFastIssueEditorVisibilities()
        this.initIssues()
      }
      this.originalIssueGroup = {}
    },
    createIssueGroup() {
      this.issueGroupEditVisible = true
    },
    deleteIssueGroup(issueGroup, index) {
      ElMessageBox.confirm(
        this.$t('issueGroupEdit.msg.delConfirmMsg', { groupName: issueGroup.label }),
        this.$t('issueGroupEdit.msg.delConfirmTitle'),
        {
          type: 'warning',
          dangerouslyUseHTMLString: true,
          draggable: true
        }
      )
        .then(() => {
          issueGroupApi.delete(issueGroup.id).then(() => {
            this.issueGroupDeleted(issueGroup)
          })
        })
        .catch((err) => {
          // Cancelled, do nothing
        })
    },
    issueGroupDeleted(deletedGroup) {
      let index = utils.indexInArray(this.issueGroups, deletedGroup.id)
      this.issueGroups.splice(index, 1)
      this.loadSprintById()

      ElMessage.success({
        message: this.$t('issueGroupEdit.msg.deleteSuccess')
      })
    },
    groupMoveEnding(event) {
      this.drag = false
      if (event.oldIndex != event.newIndex) {
        this.updateGroupSeq()
      }
    },
    updateGroupSeq() {
      let issueGroupIds = this.issueGroups.map((issueGroup) => issueGroup.id)
      issueGroupApi.updateSeq(issueGroupIds).then(() => {
        // Put the newly sorted groups back to the project, in order to keep this sort when switched to another sprint
        this.project.issueGroups = this.issueGroups
      })
      this.initIssues()
    },
    moveAllIssues(groupIndex, targetSprint) {
      let issues = this.issuesOnBoard[groupIndex].issues
      let issueIds = issues.map((issue) => issue.id)
      issueApi.batchMove(targetSprint.id, issueIds).then((res) => {
        this.sprint.issues = this.sprint.issues.filter((issue) => !issues.includes(issue))
        this.initIssues()
      })
    }
  }
}
</script>

<style lang="less" scoped>
.board-page{height:100%;display:flex;flex-direction:column}
.board-head,.delivery-board-bar{display:flex;flex-wrap:wrap;align-items:center;gap:12px;padding:12px 20px;background:var(--el-bg-color)}
.board-head{padding-bottom:4px;h2{font-size:21px;margin:3px 5px 3px 0}.range{font-size:13px;color:var(--el-text-color-secondary)}}
.delivery-board-bar{border-bottom:1px solid var(--el-border-color-lighter)}
@media(max-width:760px){.board-head,.delivery-board-bar{gap:6px;padding:6px 9px}.range{display:none}.board-head h2{font-size:17px}}
.big-board-body {
  display: flex;
  flex:1;min-height:0;overflow:auto;
  padding: 0 5px;
  background-color: #ffffff;

  .issue-group-draggable-box {width:100%;min-width:944px;
    display: flex;
    .issue-group-column {
      box-sizing: border-box;
      flex:1 0 224px;
      min-width: 224px;
      margin: 10px 6px;
      display: flex;
      flex-direction: column;
      background-color: #f5f5f5;
      border-radius: 8px;
      padding: 10px;

      .column-header {
        display: flex;
        align-items: center;
        justify-content: space-between;
        padding: 10px;

        &:hover {
          cursor: move;
        }

        .column-title-container {
          display: flex;
          align-items: center;

          .column-title {
            font-size: 14px;
            line-height: 20px;
            font-weight: 700;
            max-width: 130px;
            overflow: hidden;
            text-overflow: ellipsis;
            white-space: nowrap;
          }
          .icon-check {
            margin-left: 15px;
            color: var(--el-color-primary);
            font-weight: 800;
          }
          .issue-count {
            margin-left: 20px;
            font-size: 12px;
          }
        }

        .column-icons {
          cursor: pointer;
          visibility: hidden;
          margin-left: 8px;

          .issue-group-action {
            font-weight: 500;
            color: #bbbbbb;
            margin-left: 5px;
            padding: 5px;
            border-radius: 5px;
            font-size: 14px;

            &:hover {
              color: var(--el-color-primary);
              background-color: #e7f5f3;
            }
          }
        }
      }

      &:hover {
        .column-icons {
          visibility: visible;
        }
      }

      .issue-card-list {
        overflow: auto;
        height: 100%;

        .issue-draggable-box {
          min-height: calc(100% - 15px);
        }
      }

      .issue-card-list::-webkit-scrollbar {
        width: 0 !important;
      }
    }
  }

  .empty-column {
    min-width: 150px;
    display: flex;
  }

  .add-user-button {
    margin-top: 20px;
  }
  .issue-group-creator {
    cursor: pointer;
    margin: 10px 6px;
    color: #8c8c8c;
    font-size: 14px;
    height: 20px;
    padding: 3px 12px;
    border-radius: 5px;
    white-space: nowrap;
    display: flex;
    align-items: center;

    &:hover {
      color: var(--el-color-primary);
      background-color: #e7f5f3;
    }
    .create-issue-group-tag {
      margin-left: 5px;
    }
  }

  .drop-target-ghost-class {
    opacity: 0;
  }
}

</style>

<style lang="less">
.board-notification {
  .el-notification__content p {
    display: flex;
    align-items: center;
  }
  .avatar {
    width: 26px;
    height: 26px;
    border-radius: 15px;
    margin-right: 8px;
  }

  .issue-code {
    margin-left: 5px;
    font-weight: 500;
    color: var(--el-color-primary);
    cursor: pointer;
  }
}
</style>
