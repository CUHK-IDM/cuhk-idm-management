<template>
  <div class="issue-list-page page">
    <div class="delivery-tools"><h2 style="margin:0 12px 0 0">全部任务</h2>
     <el-select clearable placeholder="全部任务与缺陷" style="width:200px" :model-value="$route.query.filterId||($route.query.backlog?'backlog':'')" @change="choose"><el-option value="backlog" label="未排期"/><el-option v-for="f in saved" :key="f.id" :value="f.id" :label="f.name"/></el-select>
     <template v-if="$route.query.filterId"><el-button link @click="manage('edit')">重命名</el-button><el-button link @click="manage('copy')">复制</el-button><el-button link @click="manage('delete')">删除筛选器</el-button></template>
     </div>
    <IssueListNew
      v-if="filter"
      :project-id="projectId"
      :issue-filter="filter"
      column-selector-store-key="issueListColumns"
      :filter-columns="[]"
      @page-size-changed="pageSizeChanged"
      @issue-filter-changed="filterChanged">
      <template #extraActionBtns>
        <div class="ml-4">
          <IssueFilter v-model="filter" :project="project" placement="right-start" />
        </div>
      </template>
    </IssueListNew>
  </div>
</template>
<script>
import { ElMessageBox } from 'element-plus'
import IssueListNew from '@/components/issue/IssueListNew.vue'
import IssueFilter from '@/components/issue/IssueFilterNew.vue'
import { issueFilterApi } from '@/api/issue.js'

export default {
  name: 'IssueList',
  components: {
    IssueListNew,
    IssueFilter
  },
  data() {
    return {
      saved:[],projectId: null,
      project: {},
      filter: this.newFilter()
    }
  },
  watch: {
    $route(to, from) {
      const filterId = to.query.filterId
      if (filterId) {
        this.loadFilter(filterId)
      } else {
        this.filter = this.newFilter()
      }
    }
  },
  created() {
    this.projectId = this.$route.params.projectId
    this.project = this.$store.get('project')
    this.loadSaved()

    const filterId = this.$route.query.filterId
    if (filterId) {
      this.loadFilter(filterId)
    } else {
      this.filter = this.newFilter()
    }
  },
  methods: {
    async loadSaved(){this.saved=(await issueFilterApi.getMyFilters(this.projectId)).data},
    choose(key){this.$router.push({name:'IssueList',query:key==='backlog'?{backlog:1}:key?{filterId:key}:{}})},
    async manage(action){
      const id=this.$route.query.filterId
      if(action==='delete'){if(!await ElMessageBox.confirm('删除这个筛选器？').then(()=>true).catch(()=>false))return;await issueFilterApi.delete(id);this.choose('')}
      else if(action==='copy')await issueFilterApi.copy(id)
      else {const {value}=await ElMessageBox.prompt('筛选器名称','重命名',{inputValue:this.filter.name}).catch(()=>({}));if(!value?.trim())return;await issueFilterApi.update(id,{...this.filter,name:value.trim()})}
      await this.loadSaved()
    },
    newFilter() {
      return {
        projectId: this.$route.params.projectId,backlog:!!this.$route.query.backlog,
        keyword: null,
        pageSize: this.$store.get('issueListPageSize') || 10
      }
    },
    loadFilter(filterId) {
      issueFilterApi.getById(filterId).then((res) => {
        this.filter = res.data
      })
    },
    pageSizeChanged(size) {
      // Update the local store for issue list page size.
      // Don't need to handle the pagination as the IssueList component will handle it.
      this.$store.set('issueListPageSize', size)
    },
    filterChanged(newFilter) {
      this.filter = newFilter
    }
  }
}
</script>

<style lang="less" scoped>
.issue-list-page {
}
</style>
