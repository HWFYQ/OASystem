<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="projectId" placeholder="选择项目" filterable style="width: 220px" @change="onProjectChange">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-select v-model="repoId" placeholder="选择仓库" style="width: 200px" @change="onRepoChange">
        <el-option v-for="r in repos" :key="r.repo_id" :label="r.repo_name" :value="r.repo_id" />
      </el-select>
      <el-select v-model="refName" placeholder="分支 / 标签" filterable style="width: 180px" @change="onRefChange">
        <el-option-group label="分支">
          <el-option v-for="b in refs.branches" :key="'b-' + b.name" :label="b.name" :value="b.name" />
        </el-option-group>
        <el-option-group label="标签">
          <el-option v-for="t in refs.tags" :key="'t-' + t.name" :label="t.name" :value="t.name" />
        </el-option-group>
      </el-select>
      <el-button :icon="Refresh" @click="loadRefs" :disabled="!repoId">刷新</el-button>
      <el-button :icon="Connection" :loading="syncing" :disabled="!repoId" @click="syncCommits">同步提交</el-button>
      <el-button type="primary" :icon="Download" :disabled="!repoId || !refName" :loading="archiving" @click="archive">
        归档到文件管理
      </el-button>
      <el-button :icon="Setting" @click="configVisible = true">仓库配置</el-button>
      <span class="hint">代码仍存放在 Git 仓库，本页只读浏览；提交数据由定时任务同步进库</span>
    </div>

    <el-alert v-if="!repoId" type="info" :closable="false" show-icon
              title="请先在「仓库配置」里为项目添加一个仓库（Gitee / GitHub / Gitea 均可，填仓库标识与访问令牌）" />

    <!-- 拉取失败（多半是没配令牌被限流）时只提示原因，不把整页拦住：
         提交历史和仓库洞察读的都是本库，照样能翻 -->
    <el-alert v-if="repoId && refsError" type="error" :closable="false" show-icon class="mb-12" :title="refsError" />

    <el-alert v-if="repoId && !refsError && refsLoaded && !refs.branches.length && !refs.tags.length"
              type="warning" :closable="false" show-icon class="mb-12"
              title="该仓库还没有任何分支/标签（很可能是空仓库）。请先向仓库推送一次提交（比如一个 README.md），或在「仓库配置」里换一个已有代码的仓库。" />

    <el-tabs v-if="repoId" v-model="tab" class="card" @tab-change="onTabChange">
      <!-- ==================== 提交历史 ==================== -->
      <el-tab-pane label="提交历史" name="commits">
        <div class="filter-row">
          <el-select v-model="commitQuery.author" placeholder="全部作者" clearable filterable style="width: 160px" @change="resetCommitPage">
            <el-option v-for="a in authorOptions" :key="a" :label="a" :value="a" />
          </el-select>
          <el-input v-model="commitQuery.keyword" placeholder="提交信息关键词" clearable style="width: 220px"
                    @keyup.enter="resetCommitPage" @clear="resetCommitPage" />
          <el-date-picker v-model="commitQuery.range" type="daterange" value-format="YYYY-MM-DD"
                          start-placeholder="起始日期" end-placeholder="结束日期" style="width: 260px"
                          @change="resetCommitPage" />
          <el-button size="small" @click="resetCommitFilters">重置</el-button>
          <span class="text-mute">共 {{ commitTotal }} 次提交</span>
          <span class="text-mute">· 由定时任务按仓库默认分支同步进库，不随上方分支切换</span>
        </div>

        <el-table :data="commitRows" border v-loading="loading">
          <el-table-column label="提交" width="110">
            <template #default="{ row }">
              <el-link type="primary" :underline="false" @click="openCommit(row)">
                <span class="sha">{{ (row.sha || '').slice(0, 8) }}</span>
              </el-link>
            </template>
          </el-table-column>
          <el-table-column prop="message" label="提交信息" min-width="340" show-overflow-tooltip />
          <el-table-column prop="author_name" label="提交人" width="130" />
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ fmt(row.commit_time) }}</template>
          </el-table-column>
          <el-table-column label="文件" width="90" align="right">
            <template #default="{ row }">
              <span v-if="row.files_changed != null">{{ row.files_changed }}</span>
              <span v-else class="text-mute">—</span>
            </template>
          </el-table-column>
          <el-table-column label="变更" width="140">
            <template #default="{ row }">
              <template v-if="row.additions != null || row.deletions != null">
                <span class="add">+{{ row.additions ?? 0 }}</span>
                <span class="del"> -{{ row.deletions ?? 0 }}</span>
              </template>
              <span v-else class="text-mute">待补齐</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openCommit(row)">详情</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="没有匹配的提交，换个筛选条件或点「同步提交」拉一次" :image-size="70" />
          </template>
        </el-table>

        <div class="pager">
          <el-pagination
            v-model:current-page="commitPage"
            v-model:page-size="commitSize"
            :total="commitTotal"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next, jumper"
            background
            @current-change="loadCommits"
            @size-change="resetCommitPage" />
        </div>
      </el-tab-pane>

      <!-- ==================== 文件浏览 ==================== -->
      <el-tab-pane label="文件浏览" name="tree">
        <div class="tree-bar">
          <el-button :disabled="!pathStack.length" @click="goBack">返回上级</el-button>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item><a @click="gotoPath('')">根目录</a></el-breadcrumb-item>
            <el-breadcrumb-item v-for="(s, i) in pathStack" :key="i">
              <a @click="gotoPath(pathStack.slice(0, i + 1).join('/'))">{{ s }}</a>
            </el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <el-table :data="tree" border v-loading="loading" @row-click="onRowClick">
          <el-table-column label="名称" min-width="320">
            <template #default="{ row }">
              <el-icon class="ft-icon"><Folder v-if="row.type === 'dir'" /><Document v-else /></el-icon>
              <span :class="{ 'dir-name': row.type === 'dir' }">{{ row.name }}</span>
            </template>
          </el-table-column>
          <el-table-column label="大小" width="140" align="right">
            <template #default="{ row }">{{ row.type === 'dir' ? '-' : size(row.size) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="120">
            <template #default="{ row }">
              <el-button v-if="row.type === 'file'" link type="primary" @click.stop="viewFile(row)">查看内容</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <!-- 分支为空和"加载失败"是两回事：这个仓库的 master 就是空的，
                 换成 main 才有文件，所以要说清楚是哪个分支没东西 -->
            <el-empty :image-size="70"
                      :description="refName ? `分支 ${refName} 下没有文件，换一个分支试试` : '先在上方选择一个分支或标签'" />
          </template>
        </el-table>
      </el-tab-pane>

      <!-- ==================== 仓库洞察 ==================== -->
      <el-tab-pane label="仓库洞察" name="insight">
        <div class="filter-row">
          <el-radio-group v-model="insightDays" size="small" @change="loadInsight">
            <el-radio-button :value="7">近 7 天</el-radio-button>
            <el-radio-button :value="30">近 30 天</el-radio-button>
            <el-radio-button :value="90">近 90 天</el-radio-button>
          </el-radio-group>
          <span class="text-mute">统计口径：本项目全部仓库已同步的提交，增删行数依赖「补齐改动明细」采集结果</span>
        </div>

        <!-- 四个总览数字 -->
        <div class="ov-grid">
          <div class="ov-cell">
            <span class="ov-num">{{ insight.overview?.totalCommits ?? 0 }}</span>
            <span class="ov-lab">提交次数</span>
          </div>
          <div class="ov-cell">
            <span class="ov-num">{{ insight.overview?.authors ?? 0 }}</span>
            <span class="ov-lab">参与人数</span>
          </div>
          <div class="ov-cell">
            <span class="ov-num ok">+{{ insight.overview?.additions ?? 0 }}</span>
            <span class="ov-lab">新增行</span>
          </div>
          <div class="ov-cell">
            <span class="ov-num del">−{{ insight.overview?.deletions ?? 0 }}</span>
            <span class="ov-lab">删除行</span>
          </div>
          <div class="ov-cell">
            <span class="ov-num">{{ insight.overview?.changedFiles ?? 0 }}</span>
            <span class="ov-lab">改动文件</span>
          </div>
        </div>

        <div class="insight-grid">
          <!-- 活跃度：按天柱条 -->
          <section class="panel">
            <div class="panel-head">
              <div>
                <p class="kicker">CODE ACTIVITY</p>
                <h2>提交活跃度</h2>
              </div>
              <span class="panel-cap">每日提交数</span>
            </div>
            <div v-if="activityBars.length" class="act-chart">
              <div v-for="d in activityBars" :key="d.date" class="act-col">
                <div class="act-bar" :style="{ height: d.h + '%' }" :title="`${d.date} · ${d.commits} 次提交 · ${d.churn} 行`" />
              </div>
            </div>
            <el-empty v-else description="暂无提交数据" :image-size="70" />
            <div v-if="activityBars.length" class="act-axis">
              <span>{{ activityBars[0].date.slice(5) }}</span>
              <span>{{ activityBars[activityBars.length - 1].date.slice(5) }}</span>
            </div>
          </section>

          <!-- 作者贡献 -->
          <section class="panel">
            <div class="panel-head">
              <div>
                <p class="kicker">CONTRIBUTORS</p>
                <h2>作者贡献</h2>
              </div>
              <span class="panel-cap">提交数 / 净增行</span>
            </div>
            <div v-if="insight.authors?.length" class="rank-list">
              <div v-for="a in insight.authors" :key="a.author" class="rank-item">
                <span class="rank-avatar">{{ (a.author || '?').slice(0, 1) }}</span>
                <span class="rank-name" :title="a.author">{{ a.author }}</span>
                <span class="rank-bar"><i :style="{ width: authorWidth(a.commits) }" /></span>
                <span class="rank-val">{{ a.commits }} 次 · {{ a.netLines >= 0 ? '+' : '' }}{{ a.netLines }}</span>
              </div>
            </div>
            <el-empty v-else description="暂无提交数据" :image-size="70" />
          </section>

          <!-- 提交类型分布：这段投入里需求、缺陷、重构各占几成 -->
          <section class="panel">
            <div class="panel-head">
              <div>
                <p class="kicker">WORK MIX</p>
                <h2>提交类型分布</h2>
              </div>
              <span class="panel-cap">按提交信息前缀归类</span>
            </div>
            <div v-if="insight.types?.length" class="rank-list">
              <div v-for="t in insight.types" :key="t.type" class="rank-item">
                <span class="type-dot" :style="{ background: typeColor(t.type) }" />
                <span class="rank-name">{{ typeLabel(t.type) }}</span>
                <span class="rank-bar">
                  <i :style="{ width: typeWidth(t.commits), background: typeColor(t.type) }" />
                </span>
                <span class="rank-val">{{ t.commits }} 次 · {{ typePct(t.commits) }}%</span>
              </div>
            </div>
            <el-empty v-else description="暂无提交数据" :image-size="70" />
          </section>

          <!-- 模块热点 -->
          <section class="panel wide">
            <div class="panel-head">
              <div>
                <p class="kicker">HOTSPOT</p>
                <h2>模块改动热点</h2>
              </div>
              <span class="panel-cap">改动量 TOP 10 · 越靠上越不稳定</span>
            </div>
            <div v-if="insight.hotspot?.length" class="rank-list">
              <div v-for="m in insight.hotspot" :key="m.module" class="rank-item">
                <span class="rank-name mono" :title="m.module">{{ m.module }}</span>
                <span class="rank-bar"><i class="hot" :style="{ width: hotWidth(m.churn) }" /></span>
                <span class="rank-val">{{ m.churn }} 行 · {{ m.changes }} 次改动</span>
              </div>
            </div>
            <el-empty v-else description="暂无文件级改动明细，先点上方「补齐改动明细」采集一次" :image-size="70" />
            <div class="panel-foot">
              <el-button link type="primary" size="small" :loading="enriching" @click="enrichCode">补齐改动明细</el-button>
            </div>
          </section>
        </div>
      </el-tab-pane>

      <!-- ==================== 版本发布 ==================== -->
      <el-tab-pane label="版本发布" name="release">
        <el-alert type="info" :closable="false" show-icon class="mb-12"
                  :title="hasTag
                    ? '选一个 Tag，系统按两个 Tag 之间的提交自动生成变更清单，并落成一张发布单（状态为「计划中」），后续走发布评审。'
                    : '该仓库还没有打 Tag，下面先用分支代替体验流程（打 Tag 需要仓库写权限，只读令牌做不到）。生成的发布单版本号即所选分支名。'" />

        <div class="filter-row">
          <span class="f-label">本次版本</span>
          <el-select v-model="relForm.tag" placeholder="选择版本" filterable style="width: 190px" @change="relPreview = []">
            <el-option v-for="t in versionOptions" :key="t.name" :label="t.label" :value="t.name" />
          </el-select>
          <span class="f-label">上一版本</span>
          <el-select v-model="relForm.previousTag" placeholder="不选则取最近 50 条" clearable filterable style="width: 190px" @change="relPreview = []">
            <el-option v-for="t in versionOptions" :key="'p-' + t.name" :label="t.label" :value="t.name" />
          </el-select>
          <el-input v-model="relForm.title" placeholder="发布标题（留空则用 Tag 名）" style="width: 240px" />
          <el-select v-model="relForm.env" style="width: 120px">
            <el-option label="生产" value="PROD" />
            <el-option label="预发" value="STAGING" />
            <el-option label="测试" value="TEST" />
          </el-select>
          <el-button size="small" :disabled="!repoId || !relForm.tag" :loading="previewing" @click="loadPreview">预览变更</el-button>
          <el-button type="primary" size="small" :disabled="!relForm.tag" :loading="creating" @click="createRelease">生成发布单</el-button>
        </div>

        <el-table :data="relPreview" border v-loading="previewing" max-height="420">
          <el-table-column label="提交" width="110">
            <template #default="{ row }"><span class="sha">{{ (row.sha || '').slice(0, 8) }}</span></template>
          </el-table-column>
          <el-table-column prop="message" label="变更内容" min-width="380" show-overflow-tooltip />
          <!-- previewNote 返回的是 Git 原始字段名：author / date，别按库里的 author_name 取 -->
          <el-table-column prop="author" label="提交人" width="130" />
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ fmt(row.date) }}</template>
          </el-table-column>
          <template #empty>
            <el-empty :image-size="70"
                      :description="versionOptions.length
                        ? '这一版暂时没有可列出的提交，点「预览变更」重试，或换一个版本'
                        : '该仓库还没有分支或标签，先到「仓库配置」里确认仓库可用'" />
          </template>
        </el-table>
      </el-tab-pane>

      <!-- ==================== 归档记录 ==================== -->
      <el-tab-pane label="归档记录" name="archives">
        <el-table :data="archives" border v-loading="loading">
          <el-table-column prop="file_name" label="归档文件" min-width="260" show-overflow-tooltip />
          <el-table-column prop="repo_name" label="仓库" width="160" />
          <el-table-column label="版本" width="180">
            <template #default="{ row }">
              <el-tag size="small" :type="row.ref_type === 'TAG' ? 'warning' : 'info'">{{ row.ref_name }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="大小" width="120" align="right">
            <template #default="{ row }">{{ size(row.file_size) }}</template>
          </el-table-column>
          <el-table-column label="归档时间" width="180">
            <template #default="{ row }">{{ fmt(row.create_time) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="180" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="download(row)">下载</el-button>
              <el-button link type="primary" @click="locate(row)">在文件管理中查看</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="还没有归档记录，选好分支/标签后点「归档到文件管理」" :image-size="70" />
          </template>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 提交详情 -->
    <el-drawer v-model="detailVisible" title="提交详情" size="640px">
      <div v-if="detail.commit" class="commit-head">
        <div class="ch-sha">{{ detail.commit.sha }}</div>
        <div class="ch-msg">{{ detail.commit.message }}</div>
        <div class="ch-meta">
          <span>{{ detail.commit.author_name }}</span>
          <span>{{ fmt(detail.commit.commit_time) }}</span>
        </div>
        <div class="ch-stat">
          <span>{{ detail.files.length }} 个文件</span>
          <span class="add">+{{ detail.commit.additions ?? 0 }}</span>
          <span class="del">−{{ detail.commit.deletions ?? 0 }}</span>
        </div>
      </div>

      <el-table :data="detail.files" border size="small" v-loading="detailLoading">
        <el-table-column prop="file_path" label="文件" min-width="260" show-overflow-tooltip />
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="changeType(row.change_type).type" effect="light">
              {{ changeType(row.change_type).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="增删" width="120" align="right">
          <template #default="{ row }">
            <span class="add">+{{ row.additions ?? 0 }}</span>
            <span class="del"> -{{ row.deletions ?? 0 }}</span>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="这次提交还没有改动明细，点「补齐改动明细」采集" :image-size="60" />
        </template>
      </el-table>
    </el-drawer>

    <!-- 文件内容 -->
    <el-dialog v-model="fileVisible" :title="currentFile?.path || '文件内容'" width="900px" top="6vh">
      <pre class="code-view">{{ fileContent || '（空文件）' }}</pre>
      <template #footer>
        <el-button @click="fileVisible = false">关 闭</el-button>
      </template>
    </el-dialog>

    <!-- 仓库配置 -->
    <el-dialog v-model="configVisible" title="仓库配置" width="720px" top="6vh">
      <el-table :data="repos" border>
        <el-table-column prop="project_id" label="项目" width="90" />
        <el-table-column prop="platform" label="平台" width="90" />
        <el-table-column prop="repo_key" label="仓库标识" min-width="160" />
        <el-table-column prop="default_branch" label="默认分支" width="110" />
        <el-table-column label="令牌" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.has_token ? 'success' : 'info'">{{ row.has_token ? '已配置' : '未填' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="editRepo(row)">编辑</el-button>
            <el-button link type="primary" @click="testRepo(row)">测试</el-button>
            <el-button link type="danger" @click="delRepo(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-divider content-position="left">{{ form.repoId ? '编辑仓库' : '新增仓库' }}</el-divider>
      <el-form :model="form" label-width="110px">
        <el-form-item label="所属项目">
          <el-select v-model="form.projectId" filterable style="width: 240px">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="平台">
          <el-radio-group v-model="form.platform">
            <el-radio-button value="GITEE">Gitee</el-radio-button>
            <el-radio-button value="GITHUB">GitHub</el-radio-button>
            <el-radio-button value="GITEA">Gitea(自建)</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="仓库标识">
          <el-input v-model="form.repoKey" placeholder="owner/repo，如 oasys/oa-core" style="width: 320px" />
        </el-form-item>
        <el-form-item label="仓库名称">
          <el-input v-model="form.repoName" placeholder="展示用名称" style="width: 320px" />
        </el-form-item>
        <el-form-item label="访问令牌">
          <el-input v-model="form.accessToken" type="password" show-password placeholder="Gitee 私人令牌(只需只读权限)" style="width: 320px" />
        </el-form-item>
        <el-form-item label="默认分支">
          <el-input v-model="form.defaultBranch" style="width: 200px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="saveRepo">保 存</el-button>
          <el-button @click="resetForm">清 空</el-button>
        </el-form-item>
      </el-form>
      <div class="cfg-tip">
        令牌获取：Gitee → 设置 → 私人令牌 → 勾选 projects 只读权限；GitHub → Settings → Developer settings → Personal access tokens。
        令牌只用于本系统读取仓库，不会用于回写代码。
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Download, Setting, Folder, Document, Connection } from '@element-plus/icons-vue'
import {
  pmsProjectListApi, rdmGitReposApi, rdmGitRepoSaveApi, rdmGitRepoDeleteApi, rdmGitRepoTestApi,
  rdmGitRefsApi, rdmGitTreeApi, rdmGitBlobApi, rdmGitArchiveApi, rdmGitArchivesApi,
  rdmCommitPageApi, rdmCommitDetailApi, rdmCommitSyncApi, rdmReleaseNotePreview,
  rdmReleaseSyncApi, rdmCodeOverviewApi, rdmCodeAuthorsApi, rdmCodeHotspotApi,
  rdmCodeActivityApi, rdmCodeTypesApi, rdmCodeEnrichApi
} from '@/api/rdm'
import { fileDownloadApi } from '@/api/file'
import { useRouter } from 'vue-router'

const router = useRouter()
const projects = ref([])
const repos = ref([])
const projectId = ref(null)
const repoId = ref(null)
const refName = ref('')
const tab = ref('commits')

const refs = reactive({ branches: [], tags: [] })
const tree = ref([])
const archives = ref([])
const pathStack = ref([])

const loading = ref(false)
const archiving = ref(false)
const syncing = ref(false)
const enriching = ref(false)
const previewing = ref(false)
const creating = ref(false)
const refsLoaded = ref(false)
/* 分支拉取失败的原文。空仓库和拉取失败是两回事，不能都提示成「还没推送代码」 */
const refsError = ref('')
const configVisible = ref(false)
const fileVisible = ref(false)
const fileContent = ref('')
const currentFile = ref(null)

/* ==================== 提交历史 ==================== */
const commitRows = ref([])
const commitTotal = ref(0)
const commitPage = ref(1)
const commitSize = ref(20)
const authorOptions = ref([])
const commitQuery = reactive({ author: '', keyword: '', range: [] })

/* ==================== 提交详情 ==================== */
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = reactive({ commit: null, files: [] })

/* ==================== 仓库洞察 ==================== */
const insightDays = ref(30)
const insight = reactive({ overview: {}, authors: [], hotspot: [], activity: [], types: [] })

/* 提交类型的展示口径：约定式提交的前缀，配一套和状态色不打架的低饱和色 */
const TYPE_META = {
  feat: { label: '新功能', color: '#2878f0' },
  fix: { label: '缺陷修复', color: '#e0657a' },
  refactor: { label: '重构', color: '#e8681a' },
  perf: { label: '性能优化', color: '#a76bf0' },
  test: { label: '测试', color: '#2fbf71' },
  docs: { label: '文档', color: '#5aa9c9' },
  chore: { label: '构建杂项', color: '#93a0b3' },
  other: { label: '其他', color: '#c3c9d4' }
}
const typeLabel = (t) => (TYPE_META[t] || TYPE_META.other).label
const typeColor = (t) => (TYPE_META[t] || TYPE_META.other).color

/* ==================== 版本发布 ==================== */
const relPreview = ref([])
const relForm = reactive({ tag: '', previousTag: '', title: '', env: 'PROD' })

/**
 * 版本候选：优先用 Tag，仓库没有 Tag 时退回分支。
 *
 * <p>打 Tag 需要仓库的写权限，演示环境通常只有一个只读令牌；而 Git 接口对
 * 分支名和 Tag 名的解析是同一套，所以退回分支能让这条流程先跑通，
 * 不至于卡在一个空下拉上。</p>
 */
const versionOptions = computed(() => {
  const tags = (refs.tags || []).map(t => ({ name: t.name, label: t.name }))
  if (tags.length) return tags
  return (refs.branches || []).map(b => ({ name: b.name, label: `${b.name}（分支）` }))
})
const hasTag = computed(() => (refs.tags || []).length > 0)

const form = reactive({
  repoId: null, projectId: null, platform: 'GITEE', repoKey: '', repoName: '',
  accessToken: '', defaultBranch: 'master'
})

const fmt = (v) => (v ? String(v).replace('T', ' ').slice(0, 19) : '-')
const size = (v) => {
  const n = Number(v || 0)
  if (!n) return '-'
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB'
  return (n / 1024 / 1024).toFixed(2) + ' MB'
}

/* ==================== 载入 ==================== */

async function loadProjects() {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  if (!projectId.value && projects.value.length) {
    projectId.value = projects.value[0].project_id
    await loadRepos()
  }
}

async function loadRepos() {
  repos.value = await rdmGitReposApi(projectId.value).catch(() => []) || []
  if (repos.value.length) {
    if (!repos.value.some(r => r.repo_id === repoId.value)) {
      // 优先落到配了令牌的仓库：同项目里常有几条占位配置（oasys/oa-core 之类）
      // 根本没配令牌，默认选中它只会让人一进来就撞 403
      const usable = repos.value.find(r => r.has_token) || repos.value[0]
      repoId.value = usable.repo_id
    }
    await loadRefs()
  } else {
    repoId.value = null
    tree.value = []; commitRows.value = []; archives.value = []
  }
}

function onProjectChange() {
  repoId.value = null
  relPreview.value = []
  loadRepos()
  loadAuthors()
}

async function onRepoChange() {
  pathStack.value = []
  tree.value = []
  relPreview.value = []
  relForm.tag = ''
  relForm.previousTag = ''
  relForm.title = ''
  commitPage.value = 1
  await loadRefs()
}

async function loadRefs() {
  if (!repoId.value) return
  refsLoaded.value = false
  refsError.value = ''
  const data = await rdmGitRefsApi(repoId.value).catch((e) => {
    // 没配令牌、令牌失效、被限流都会落到这里。提交历史读的是本库，不受影响，
    // 所以只在页面上留一条说得清的原因，不弹窗打断操作。
    refsError.value = e?.response?.data?.message
      || '分支列表加载失败，可能是仓库未配置访问令牌或已被限流'
    return null
  })
  refs.branches = data?.branches || []
  refs.tags = data?.tags || []
  refsLoaded.value = true
  refName.value = refs.branches.length ? refs.branches[0].name : ''
  if (refs.branches.length) await Promise.all([loadTree(), loadArchives()])
  await loadCommits()
}

function onRefChange() {
  pathStack.value = []
  // 先把旧分支的内容清掉：loadTree 有「不在文件浏览页签就不请求」的守卫，
  // 而 onTabChange 又是靠「tree 为空」判断要不要首次加载。不清空的话，
  // 在别的页签切了分支，再切回文件浏览时会因为还有数据被跳过，
  // 于是继续显示上一个分支的文件——看着就是"切了没反应"。
  tree.value = []
  loadTree()
}

/** 页签首次进入才拉数据，避免一进页面就打四个接口 */
function onTabChange(name) {
  if (name === 'commits') loadCommits()
  if (name === 'tree' && !tree.value.length) loadTree()
  if (name === 'insight') loadInsight()
  if (name === 'release') ensureReleaseReady()
  if (name === 'archives') loadArchives()
}

/* 页签切换统一走 onTabChange，这里不再另挂 watch，否则 tree 会请求两次 */

/* ==================== 提交历史 ==================== */

async function loadCommits() {
  if (!repoId.value) return
  loading.value = true
  try {
    const params = {
      author: commitQuery.author || undefined,
      keyword: commitQuery.keyword || undefined,
      from: commitQuery.range?.[0] || undefined,
      to: commitQuery.range?.[1] || undefined,
      page: commitPage.value,
      size: commitSize.value
    }
    const res = await rdmCommitPageApi(repoId.value, params).catch(() => null)
    commitRows.value = res?.rows || []
    commitTotal.value = res?.total || 0
  } finally {
    loading.value = false
  }
}

function resetCommitPage() { commitPage.value = 1; loadCommits() }

function resetCommitFilters() {
  commitQuery.author = ''
  commitQuery.keyword = ''
  commitQuery.range = []
  resetCommitPage()
}

async function loadAuthors() {
  const rows = await rdmCodeAuthorsApi({ projectId: projectId.value, days: 365 }).catch(() => []) || []
  authorOptions.value = rows.map(r => r.author).filter(Boolean)
}

async function openCommit(row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.commit = row
  detail.files = []
  try {
    const res = await rdmCommitDetailApi(repoId.value, row.sha).catch(() => null)
    if (res?.commit) detail.commit = res.commit
    detail.files = res?.files || []
  } finally {
    detailLoading.value = false
  }
}

/** 改动类型：A 新增 / D 删除 / R 重命名 / M 修改 */
function changeType (t) {
  const v = String(t || 'M').toUpperCase()
  if (v.startsWith('A')) return { label: '新增', type: 'success' }
  if (v.startsWith('D')) return { label: '删除', type: 'danger' }
  if (v.startsWith('R')) return { label: '重命名', type: 'warning' }
  return { label: '修改', type: 'primary' }
}

async function syncCommits() {
  if (!repoId.value) return
  syncing.value = true
  try {
    const res = await rdmCommitSyncApi(repoId.value)
    ElMessage.success(`同步完成：拉取 ${res.commits ?? 0} 条，新增 ${res.inserted ?? 0} 条`)
    await Promise.all([loadCommits(), loadAuthors()])
  } catch (e) {
    // 把后端那句话原样带出来：403 限流和仓库标识写错，需要的处理完全不一样
    ElMessage.error(e?.response?.data?.message || '同步失败，请检查仓库标识与访问令牌')
  } finally {
    syncing.value = false
  }
}

/* ==================== 文件浏览 ==================== */

async function loadTree() {
  if (!repoId.value || tab.value !== 'tree') return
  loading.value = true
  tree.value = await rdmGitTreeApi(repoId.value, refName.value, pathStack.value.join('/')).catch(() => []) || []
  loading.value = false
}

async function loadArchives() {
  archives.value = await rdmGitArchivesApi({ projectId: projectId.value }).catch(() => []) || []
}

function onRowClick(row) {
  if (row.type === 'dir') {
    pathStack.value = pathStack.value.concat(row.name)
    loadTree()
  }
}

function goBack() { pathStack.value = pathStack.value.slice(0, -1); loadTree() }
function gotoPath(p) { pathStack.value = p ? p.split('/') : []; loadTree() }

async function viewFile(row) {
  currentFile.value = row
  fileContent.value = ''
  fileVisible.value = true
  const data = await rdmGitBlobApi(repoId.value, refName.value, row.path).catch(() => null)
  fileContent.value = data?.content || '（无法读取内容）'
}

/* ==================== 仓库洞察 ==================== */

async function loadInsight() {
  const params = { projectId: projectId.value || undefined, days: insightDays.value }
  const [ov, au, hs, ac, tp] = await Promise.all([
    rdmCodeOverviewApi(params).catch(() => ({})),
    rdmCodeAuthorsApi(params).catch(() => []),
    rdmCodeHotspotApi(params).catch(() => []),
    rdmCodeActivityApi(params).catch(() => []),
    rdmCodeTypesApi(params).catch(() => [])
  ])
  insight.overview = ov || {}
  insight.authors = au || []
  insight.hotspot = hs || []
  insight.activity = ac || []
  insight.types = tp || []
}

/** 柱子按当段最大值归一，全 0 时给一个矮底线，避免整排看不见 */
const activityBars = computed(() => {
  const rows = insight.activity || []
  const max = Math.max(1, ...rows.map(r => Number(r.commits) || 0))
  return rows.map(r => ({
    date: String(r.date).slice(5),
    commits: Number(r.commits) || 0,
    churn: Number(r.churn) || 0,
    h: Math.round((Number(r.commits) || 0) / max * 100)
  }))
})

function authorWidth (n) {
  const max = Math.max(1, ...(insight.authors || []).map(a => Number(a.commits) || 0))
  return `${Math.max(4, Math.round((Number(n) || 0) / max * 100))}%`
}

function hotWidth (n) {
  const max = Math.max(1, ...(insight.hotspot || []).map(m => Number(m.churn) || 0))
  return `${Math.max(4, Math.round((Number(n) || 0) / max * 100))}%`
}

const typeTotal = computed(() => (insight.types || []).reduce((s, t) => s + (Number(t.commits) || 0), 0))

function typeWidth (n) {
  const max = Math.max(1, ...(insight.types || []).map(t => Number(t.commits) || 0))
  return `${Math.max(4, Math.round((Number(n) || 0) / max * 100))}%`
}

function typePct (n) {
  const total = typeTotal.value
  return total ? Math.round((Number(n) || 0) / total * 100) : 0
}

async function enrichCode() {
  enriching.value = true
  try {
    const res = await rdmCodeEnrichApi().catch(() => null)
    ElMessage.success(res ? `已补齐 ${res.enriched ?? 0} 条提交的改动明细` : '补齐失败，请稍后再试')
    await Promise.all([loadInsight(), loadCommits()])
  } finally {
    enriching.value = false
  }
}

/* ==================== 版本发布 ==================== */

async function loadPreview() {
  if (!repoId.value || !relForm.tag) return
  previewing.value = true
  try {
    relPreview.value = await rdmReleaseNotePreview({
      repoId: repoId.value, tag: relForm.tag, previousTag: relForm.previousTag || undefined
    }) || []
    if (!relPreview.value.length) ElMessage.info('这一版没有可列出的提交，换个版本或检查上一版本是否选反了')
  } catch (e) {
    relPreview.value = []
    ElMessage.error(e?.response?.data?.message || '拉取变更清单失败')
  } finally {
    previewing.value = false
  }
}

/**
 * 进「版本发布」页签时把能自动填的都填上。
 *
 * <p>原来是三级空白：版本没选、上一版没选、表格也没内容，看着像功能坏了，
 * 其实只差一次选择。这里默认取主分支（或第一个候选）并直接拉一次清单，
 * 进页签就能看到这一版改了什么。上一版本故意留空——默认挑另一条分支
 * 去截断，很容易截出空表。</p>
 */
async function ensureReleaseReady() {
  if (!repoId.value || !versionOptions.value.length) return
  if (!relForm.tag) {
    const preferred = versionOptions.value.find(v => /^(main|master)$/i.test(v.name))
      || versionOptions.value[0]
    relForm.tag = preferred.name
    if (!relForm.title) {
      const repo = repos.value.find(r => r.repo_id === repoId.value)
      relForm.title = `${repo?.repo_name || '发布'} ${preferred.name}`
    }
  }
  if (!relPreview.value.length) await loadPreview()
}

async function createRelease() {
  if (!relForm.tag) return
  creating.value = true
  try {
    const res = await rdmReleaseSyncApi({
      repoId: repoId.value,
      projectId: projectId.value,
      tag: relForm.tag,
      previousTag: relForm.previousTag || undefined,
      title: relForm.title || undefined,
      env: relForm.env
    }).catch(() => null)
    if (res?.releaseId) {
      ElMessage.success(`发布单已生成（#${res.releaseId}），可在「版本发布」里继续走评审`)
      router.push('/rdm/release')
    } else {
      ElMessage.error('生成失败，请先确认仓库与 Tag')
    }
  } finally {
    creating.value = false
  }
}

/* ==================== 归档 ==================== */

async function archive() {
  await ElMessageBox.confirm(`将把 ${refName.value} 的源码打包存入文件管理，确认继续？`, '归档源码', { type: 'info' })
  archiving.value = true
  try {
    const res = await rdmGitArchiveApi(repoId.value, {
      ref: refName.value,
      refType: refs.tags.some(t => t.name === refName.value) ? 'TAG' : 'BRANCH'
    })
    ElMessage.success(`已归档：${res.fileName}，可在「文件管理」中下载`)
    tab.value = 'archives'
    loadArchives()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '归档失败，请检查分支名与令牌权限')
  } finally {
    archiving.value = false
  }
}

function download(row) { if (row.file_id) fileDownloadApi(row.file_id) }
function locate(row) { router.push('/file/index') }

/* ==================== 仓库配置 ==================== */

async function saveRepo() {
  if (!form.projectId || !form.repoKey) { ElMessage.warning('项目与仓库标识必填'); return }
  await rdmGitRepoSaveApi({ ...form })
  ElMessage.success('已保存')
  resetForm()
  loadRepos()
}

function editRepo(row) {
  Object.assign(form, {
    repoId: row.repo_id, projectId: row.project_id, platform: row.platform || 'GITEE',
    repoKey: row.repo_key, repoName: row.repo_name, accessToken: '', defaultBranch: row.default_branch || 'master'
  })
}

function resetForm() {
  Object.assign(form, {
    repoId: null, projectId: projectId.value, platform: 'GITEE', repoKey: '', repoName: '',
    accessToken: '', defaultBranch: 'master'
  })
}

async function testRepo(row) {
  try {
    const res = await rdmGitRepoTestApi(row.repo_id)
    ElMessage.success(`连接成功：${res.fullName}（默认分支 ${res.defaultBranch}）`)
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '连接失败，请检查仓库标识与令牌')
  }
}

async function delRepo(row) {
  await ElMessageBox.confirm(`确认删除仓库「${row.repo_name}」？`, '删除', { type: 'warning' })
  await rdmGitRepoDeleteApi(row.repo_id)
  ElMessage.success('已删除')
  loadRepos()
}

onMounted(async () => {
  await loadProjects()
  await loadAuthors()
  await loadArchives()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.card { background: var(--oa-surface, #fff); border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.rdm-toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.hint { color: var(--oa-muted, #909399); font-size: 13px; margin-left: 6px; }
.sha { font-family: Consolas, monospace; color: #1677d9; }
.add { color: #2fbf71; }
.del { color: #e0657a; }
.tree-bar { display: flex; align-items: center; gap: 12px; margin-bottom: 10px; }
.tree-bar a { cursor: pointer; color: #1677d9; }
.ft-icon { margin-right: 6px; color: var(--oa-muted, #909399); vertical-align: -2px; }
.dir-name { color: #1677d9; cursor: pointer; }
.code-view { background: var(--oa-surface-muted, #fafafa); border: 1px solid var(--oa-border, #e4e7ed); border-radius: 6px;
  padding: 14px 16px; max-height: 60vh; overflow: auto; font-family: Consolas, monospace; font-size: 14px; line-height: 1.7; margin: 0; }
.cfg-tip { color: var(--oa-muted, #909399); font-size: 13px; line-height: 1.8; margin-top: 8px; }
.mb-12 { margin-bottom: 12px; }
.text-mute { color: var(--oa-muted, #909399); font-size: 13px; }
.f-label { font-size: 13px; color: var(--oa-muted, #909399); }
.filter-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; padding: 12px 2px 2px; }

/* ---- 仓库洞察 ---- */
.ov-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: 10px; margin-bottom: 14px; }
.ov-cell { display: flex; flex-direction: column; gap: 4px; padding: 12px 14px; border-radius: 8px;
  background: var(--oa-surface-muted, #f7f9fc); border: 1px solid var(--oa-border, #ebeef5); }
.ov-num { font-size: 24px; font-weight: 700; color: var(--oa-text, #303133); font-variant-numeric: tabular-nums; line-height: 1.2; }
.ov-num.ok { color: #2fbf71; }
.ov-num.del { color: #e0657a; }
.ov-lab { font-size: 13px; color: var(--oa-muted, #909399); }

/* 三块并排（活跃度 / 作者 / 类型），热点占满下一行。
   auto-fit 会按窗口宽度多排出空列，最右边就空着一块，所以这里直接钉死列数 */
.insight-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
/* 三栏之间的竖线分隔：画在栏间 gap 的正中；换行行首、整行宽面板不画 */
.insight-grid > .panel { position: relative; }
.insight-grid > .panel + .panel:not(.wide)::before {
  content: ''; position: absolute; left: -6px; top: 12px; bottom: 12px; width: 1px;
  background: var(--oa-border, #ebeef5); pointer-events: none;
}
/* 三栏与热点面板之间的一条贯穿横线：画在热点面板顶缘上方 12px（正好贴三栏底缘，
   gap 12px），宽度为整个板块，与三栏底线合并后的板块收尾线同一套语言 */
.insight-grid > .panel.wide::before {
  content: ''; position: absolute; left: 0; right: 0; top: -12px; height: 1px;
  background: var(--oa-border, #ebeef5); pointer-events: none;
}
@media (max-width: 1440px) { .insight-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .insight-grid > .panel:nth-child(odd)::before { display: none; } }
@media (max-width: 900px) { .insight-grid { grid-template-columns: minmax(0, 1fr); } .insight-grid > .panel::before { display: none; } }
.panel { padding: 14px 16px; border-radius: 8px; background: var(--oa-surface, #fff); border: 1px solid var(--oa-border, #ebeef5); }
.panel.wide { grid-column: 1 / -1; }
.panel-head { display: flex; align-items: flex-end; justify-content: space-between; margin-bottom: 12px; }
.kicker { margin: 0 0 2px; font-size: 11px; letter-spacing: .12em; color: var(--oa-muted, #a0a6b1); text-transform: uppercase; }
.panel-head h2 { margin: 0; font-size: 15px; font-weight: 600; color: var(--oa-text, #303133); }
.panel-cap { font-size: 12px; color: var(--oa-muted, #909399); }
.panel-foot { margin-top: 10px; display: flex; justify-content: flex-end; }

.act-chart { display: flex; align-items: flex-end; gap: 3px; height: 110px; padding-top: 4px; }
.act-col { flex: 1; display: flex; align-items: flex-end; height: 100%; }
.act-bar { width: 100%; min-height: 2px; border-radius: 2px 2px 0 0;
  background: linear-gradient(180deg, #79b3ff, #2878f0); transition: opacity .15s; }
.act-bar:hover { opacity: .75; }
.act-axis { display: flex; justify-content: space-between; margin-top: 6px; font-size: 12px; color: var(--oa-muted, #909399); }

.rank-list { display: flex; flex-direction: column; gap: 8px; }
.rank-item { display: flex; align-items: center; gap: 10px; }
.rank-avatar { width: 22px; height: 22px; flex: none; border-radius: 5px; text-align: center; line-height: 22px;
  font-size: 12px; font-weight: 600; color: #2878f0; background: rgba(40, 120, 240, .12); }
.type-dot { width: 8px; height: 8px; flex: none; border-radius: 2px; }
.rank-name { width: 120px; flex: none; font-size: 13px; color: var(--oa-text, #303133);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rank-name.mono { font-family: Consolas, monospace; width: 220px; }
.rank-bar { flex: 1; height: 6px; border-radius: 3px; background: var(--oa-border, #eef1f6); overflow: hidden; }
.rank-bar i { display: block; height: 100%; border-radius: 3px; background: #2878f0; }
.rank-bar i.hot { background: #e8681a; }
.rank-val { flex: none; width: 130px; text-align: right; font-size: 12px; color: var(--oa-muted, #909399);
  font-variant-numeric: tabular-nums; }

/* ---- 提交详情 ---- */
.commit-head { margin-bottom: 14px; padding-bottom: 12px; border-bottom: 1px solid var(--oa-border, #ebeef5); }
.ch-sha { font-family: Consolas, monospace; font-size: 13px; color: var(--oa-muted, #909399); word-break: break-all; }
.ch-msg { margin: 6px 0 8px; font-size: 15px; font-weight: 600; color: var(--oa-text, #303133); white-space: pre-wrap; }
.ch-meta { display: flex; gap: 14px; font-size: 13px; color: var(--oa-muted, #909399); }
.ch-stat { display: flex; gap: 14px; margin-top: 8px; font-size: 13px; color: var(--oa-muted, #909399); }

/* 标签页标题沿用系统正文字号 */
:deep(.el-tabs__item) { font-size: 14px; }
:deep(.el-breadcrumb__inner) { font-size: 14px; }
</style>
