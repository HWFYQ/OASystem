<template>
  <div class="screen-root">
    <div class="screen-bg" />
    <!-- 进入大屏的 HUD 载入动画 -->
    <ScreenBoot v-if="booting" :title="screenTitle" @done="booting = false" />
    <!-- 纵向滚动容器：内容不再被压成一屏，运营总览超出一屏时向下滚动即可 -->
    <div ref="scrollEl" class="screen-scroll">
      <div class="screen-canvas" :style="canvasStyle">
        <div ref="stageEl" class="screen-stage" :style="stageStyle">
      <!-- 顶部标题栏 -->
      <header class="screen-header">
        <div class="header-side header-left">
          <!-- 时间维度筛选项由后端 /api/screen/profile 下发，前端不写死文案与窗口边界 -->
          <div v-if="ranges.length" class="range-picker">
            <button
              v-for="item in ranges" :key="item.key" type="button"
              :class="['range-item', { active: rangeKey === item.key }]"
              :title="item.hint" @click="pickRange(item.key)"
            >
              {{ item.label }}
            </button>
          </div>
          <span class="side-sep" />
          <span class="live-dot" />
          <span class="side-text">系统运行正常</span>
          <span class="side-sep" />
          <span class="side-text dim">{{ nowDate }} {{ nowWeek }}</span>
        </div>

        <div class="header-center">
          <span class="hdr-wing wing-left" />
          <div class="hdr-title-wrap">
            <h1 class="hdr-title">{{ screenTitle }}</h1>
            <p class="hdr-en">{{ screenSubtitle }}</p>
          </div>
          <span class="hdr-wing wing-right" />
        </div>

        <div class="header-side header-right">
          <span v-if="currentUser.realName" class="user-chip">
            {{ currentUser.realName }}<em>{{ currentUser.roleName || currentUser.deptName }}</em>
          </span>
          <span class="clock">{{ nowTime }}</span>
          <span class="side-sep" />
          <el-button size="small" class="ghost-btn" :icon="FullScreen" @click="toggleFullscreen">
            {{ isFullscreen ? '退出全屏' : '全屏' }}
          </el-button>
          <el-button size="small" class="ghost-btn" :icon="Back" @click="goBack">返回</el-button>
        </div>
      </header>
      <div class="header-line"><i /></div>

      <!-- 主体：屏列表由后端 /api/screen/profile 下发 -->
      <main class="screen-body">
        <!-- ============ overview：运营总览 / 我的流程 ============ -->
        <section
          v-show="activeKey === 'overview'"
          class="panel-grid rows-4 overview-long"
          :class="isPersonal ? 'is-personal' : 'is-org'"
        >
          <!-- 个人版 · 我的流程 -->
          <template v-if="isPersonal">
            <div class="kpi-row" :class="{ five: kpiOf(overview).length > 4 }">
              <article v-for="item in kpiOf(overview)" :key="item.key" class="kpi-card" :class="kpiTone(item)">
                <span class="kpi-icon"><el-icon><component :is="kpiIcon(item)" /></el-icon></span>
                <div class="kpi-text">
                  <p class="kpi-label">{{ item.label }}</p>
                  <p class="kpi-value">
                    <CountTo :value="item.value" /><span v-if="item.unit" class="kpi-unit">{{ item.unit }}</span>
                  </p>
                </div>
                <i class="kpi-sweep" />
              </article>
            </div>

            <!-- 全国分布大图跨两列，右侧挂地区在岗排行，本人所在地区单独高亮 -->
            <article class="panel map-panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="全国人员分布" sub="headcount by region" />
              <div class="map-deck">
                <div class="map-stage-wrap">
                  <div class="map-halo" aria-hidden="true" />
                  <ChartBox :empty="!mapReady || !regionRows.length">
                    <v-chart v-if="mapReady" :option="regionMapOption" autoresize />
                  </ChartBox>
                </div>
                <ul v-if="regionRows.length" class="region-rank">
                  <li
                    v-for="(item, i) in regionRankRows" :key="item.name"
                    :class="{ self: item.name === selfRegion }"
                  >
                    <span class="rr-rank">{{ i + 1 }}</span>
                    <span class="rr-name">{{ item.name }}</span>
                    <span class="rr-value">{{ item.headcount }}</span>
                    <span class="rr-track"><i :style="{ width: regionWidth(item.headcount) }" /></span>
                  </li>
                </ul>
              </div>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我的流程类型排行" sub="by process type" />
              <ChartBox :empty="!myTypeRows.length">
                <v-chart :option="myTypeRankOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我的考勤构成" sub="attendance status" />
              <ChartBox :empty="!attendStackRows.length">
                <v-chart :option="attendCompositionOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我的流程状态堆叠" sub="by type & status" />
              <ChartBox :empty="!typeStackRows.length">
                <v-chart :option="typeStackOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我发起的流程类型" sub="by process type" />
              <ChartBox :empty="!overview?.typeDistribution?.length">
                <v-chart :option="overviewTypeOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="我发起 / 我办结" :sub="rangeHint" />
              <ChartBox :empty="!overviewTrendLabels.length">
                <v-chart :option="overviewTrendOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我的发起量 / 办结量" :sub="rangeHint" />
              <ChartBox :empty="!overviewTrendLabels.length">
                <v-chart :option="flowComboOption" autoresize />
              </ChartBox>
            </article>

            <!-- 个人版主视觉 -->
            <article class="panel span-2 core-panel">
              <i class="panel-corner" />
              <PanelTitle title="我的流程中枢" sub="my process core" />
              <ScreenCore
                :value="kpiOf(overview)[0]?.value ?? 0"
                :label="kpiOf(overview)[0]?.label || ''"
                :bars="myCoreBars"
                layout="row"
                :size="180"
              />
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我发起流程的状态构成" :sub="rangeHint" />
              <ChartBox :empty="!overview?.statusDistribution?.length">
                <v-chart :option="myStatusOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-3 feed-panel">
              <i class="panel-corner" />
              <PanelTitle title="我最近的流程" :sub="rangeHint" />
              <div class="feed-viewport feed-viewport-row">
                <div
                  class="feed-track feed-track-row" :class="{ 'is-scroll-row': (overview?.recentProcesses?.length || 0) > 4 }"
                  :style="{ animationDuration: recentScrollDuration }"
                >
                  <p v-if="!overview?.recentProcesses?.length" class="feed-empty">暂无流程记录</p>
                  <div
                    v-for="(item, index) in recentRows" :key="`${index}-${item.applyTime}`"
                    class="feed-item recent-item"
                  >
                    <span class="feed-time">{{ item.applyTime }}</span>
                    <span class="feed-type">{{ item.typeName }}</span>
                    <span class="feed-status" :style="{ color: statusColor(item) }">{{ item.statusName }}</span>
                  </div>
                </div>
              </div>
            </article>
          </template>

          <!-- 组织 / 部门版 · 运营总览 -->
          <template v-else>
            <div class="kpi-row" :class="{ five: kpiOf(overview).length > 4 }">
              <article v-for="item in kpiOf(overview)" :key="item.key" class="kpi-card" :class="kpiTone(item)">
                <span class="kpi-icon"><el-icon><component :is="kpiIcon(item)" /></el-icon></span>
                <div class="kpi-text">
                  <p class="kpi-label">{{ item.label }}</p>
                  <p class="kpi-value">
                    <CountTo :value="item.value" /><span v-if="item.unit" class="kpi-unit">{{ item.unit }}</span>
                  </p>
                </div>
                <i class="kpi-sweep" />
              </article>
            </div>

            <!-- 全国分布大图跨两列：右侧挂地区在岗排行，地图区不再孤零零地漂在中间 -->
            <article class="panel map-panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="全国人员分布" sub="headcount by region" />
              <div class="map-deck">
                <div class="map-stage-wrap">
                  <div class="map-halo" aria-hidden="true" />
                  <ChartBox :empty="!mapReady || !regionRows.length">
                    <v-chart v-if="mapReady" :option="regionMapOption" autoresize />
                  </ChartBox>
                </div>
                <ul v-if="regionRows.length" class="region-rank">
                  <li v-for="(item, i) in regionRankRows" :key="item.name">
                    <span class="rr-rank">{{ i + 1 }}</span>
                    <span class="rr-name">{{ item.name }}</span>
                    <span class="rr-value">{{ item.headcount }}</span>
                    <span class="rr-track"><i :style="{ width: regionWidth(item.headcount) }" /></span>
                  </li>
                </ul>
              </div>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="部门流程量排行" sub="started by dept" />
              <ChartBox :empty="!deptRankRows.length">
                <v-chart :option="deptRankOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="各部门考勤构成" sub="attendance status" />
              <ChartBox :empty="!attendStackRows.length">
                <v-chart :option="attendCompositionOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="各类型流程状态构成" sub="radial by type & status" />
              <div class="radial-wrap">
                <ChartBox :empty="!typeStackRows.length">
                  <v-chart :option="typeRadialOption" autoresize />
                </ChartBox>
                <!-- 与径向图同心的旋转扫描光带：纯 CSS，不参与图表绘制 -->
                <i v-if="typeStackRows.length" class="radial-scan" />
              </div>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="流程类型分布" sub="by process type" />
              <ChartBox :empty="!overview?.typeDistribution?.length">
                <v-chart :option="overviewTypeOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="流程发起 / 办结" :sub="rangeHint" />
              <ChartBox :empty="!overviewTrendLabels.length">
                <v-chart :option="overviewTrendOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="部门办结效率排行" sub="avg hours (lower is better)" />
              <ChartBox :empty="!overview?.deptEfficiency?.length">
                <v-chart :option="deptEfficiencyOption" autoresize />
              </ChartBox>
            </article>

            <!-- 抽象科技主视觉：中间同心环 + 右侧等轴测柱群，两侧各挂一条数据带把横向空间填满 -->
            <article class="panel span-2 core-panel">
              <i class="panel-corner" />
              <PanelTitle title="运营中枢" sub="operation core" />
              <div class="core-deck">
                <!-- 左：后端下发的 KPI，前端只做展示映射 -->
                <div class="deck-col">
                  <p class="deck-cap">运行体征<em>vitals</em></p>
                  <ul class="deck-vitals">
                    <li v-for="item in coreVitals" :key="item.key" :class="kpiTone(item)">
                      <span class="dv-name">{{ item.label }}</span>
                      <span class="dv-value">
                        {{ item.value }}<em v-if="item.unit">{{ item.unit }}</em>
                      </span>
                      <span class="dv-track"><i /></span>
                    </li>
                  </ul>
                </div>

                <ScreenCore :value="coreValue" label="在岗人数" :bars="coreBars" layout="row" :size="200" />

                <!-- 右：流程类型分布 Top，条形长度按本组最大值归一到 0~100%（纯视觉映射） -->
                <div class="deck-col">
                  <p class="deck-cap">类型分布<em>by type</em></p>
                  <ul class="deck-types">
                    <li v-for="(item, i) in coreTypes" :key="item.name">
                      <span class="dt-rank">{{ i + 1 }}</span>
                      <span class="dt-name">{{ item.name }}</span>
                      <span class="dt-value">{{ item.value }}</span>
                      <span class="dt-track"><i :style="{ width: coreTypeWidth(item.value) }" /></span>
                    </li>
                  </ul>
                </div>
              </div>
            </article>

            <article class="panel feed-panel">
              <i class="panel-corner" />
              <PanelTitle title="实时审批流水" sub="refresh every 5s" />
              <div class="feed-viewport">
                <div
                  class="feed-track" :class="{ 'is-scroll': stream.length > 6 }"
                  :style="{ animationDuration: feedScrollDuration }"
                >
                  <p v-if="!stream.length" class="feed-empty">暂无流程记录</p>
                  <div v-for="(item, index) in feedRows" :key="`${index}-${item.processId}`" class="feed-item">
                    <span class="feed-time">{{ item.applyTime }}</span>
                    <span class="feed-name">{{ item.applicant }}</span>
                    <span class="feed-type">{{ item.typeName }}</span>
                    <span class="feed-status" :style="{ color: statusColor(item) }">{{ item.statusName }}</span>
                  </div>
                </div>
              </div>
            </article>
          </template>
        </section>

        <!-- ============ approval：审批专项 / 待我审批 ============ -->
        <!-- 屏 2 共四行内容区：KPI + 三行面板，显式定义行高避免溢出 imaginary-row -->
        <section
          v-show="activeKey === 'approval'"
          class="panel-grid rows-4 approval-screen"
          :class="isPersonal ? 'is-personal' : 'is-org'"
        >
          <!-- 个人版 · 待我审批 -->
          <template v-if="isPersonal">
            <div class="kpi-row" :class="{ five: kpiOf(approval).length > 4 }">
              <article v-for="item in kpiOf(approval)" :key="item.key" class="kpi-card" :class="kpiTone(item)">
                <span class="kpi-icon"><el-icon><component :is="kpiIcon(item)" /></el-icon></span>
                <div class="kpi-text">
                  <p class="kpi-label">{{ item.label }}</p>
                  <p class="kpi-value">
                    <CountTo :value="item.value" /><span v-if="item.unit" class="kpi-unit">{{ item.unit }}</span>
                  </p>
                </div>
                <i class="kpi-sweep" />
              </article>
            </div>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="我的审批时效分布" sub="my handling duration" />
              <ChartBox :empty="!approval?.durationDistribution?.some(i => i.value)">
                <v-chart :option="myDurationOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我处理过的流程类型" sub="types i handled" />
              <ChartBox :empty="!approval?.typeHandled?.length">
                <v-chart :option="myTypeHandledOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-3 feed-panel">
              <i class="panel-corner" />
              <PanelTitle title="待我处理的任务" sub="my pending tasks" />
              <div class="feed-viewport">
                <div
                  class="feed-track" :class="{ 'is-scroll': pendingRows.length > 4 }"
                  :style="{ animationDuration: pendingScrollDuration }"
                >
                  <p v-if="!approval?.pendingTasks?.length" class="feed-empty">暂无待办任务</p>
                  <div v-for="(item, index) in pendingRows" :key="`${index}-${item.processName}`" class="feed-item task-item">
                    <span class="feed-time">{{ item.arriveTime }}</span>
                    <span class="feed-name">{{ item.applicant }}</span>
                    <span class="feed-type">{{ item.typeName }}</span>
                    <span class="feed-status" :style="{ color: item.overdue ? scrC('danger') : scrC('mint') }">
                      {{ item.overdue ? '已超期' : '待处理' }}
                    </span>
                  </div>
                </div>
              </div>
            </article>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="我的办结量趋势" :sub="rangeHint" />
              <ChartBox :empty="!approval?.handledTrend?.length">
                <v-chart :option="myHandledTrendOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我的待办积压时长" sub="pending age" />
              <ChartBox :empty="!approval?.pendingAge?.some(i => i.value)">
                <v-chart :option="pendingAgeOption" autoresize />
              </ChartBox>
            </article>
          </template>

          <!-- 组织 / 部门版 · 审批专项 -->
          <template v-else>
            <div class="kpi-row" :class="{ five: kpiOf(approval).length > 4 }">
              <article v-for="item in kpiOf(approval)" :key="item.key" class="kpi-card" :class="kpiTone(item)">
                <span class="kpi-icon"><el-icon><component :is="kpiIcon(item)" /></el-icon></span>
                <div class="kpi-text">
                  <p class="kpi-label">{{ item.label }}</p>
                  <p class="kpi-value">
                    <CountTo :value="item.value" /><span v-if="item.unit" class="kpi-unit">{{ item.unit }}</span>
                  </p>
                </div>
                <i class="kpi-sweep" />
              </article>
            </div>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="审批时效热力图" sub="department × duration" />
              <ChartBox :empty="!approval?.heatmap?.length">
                <v-chart :option="heatmapOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="审批人效率 TOP10" sub="handled tasks" />
              <ChartBox :empty="!approval?.topApprovers?.length">
                <v-chart :option="topApproverOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-3">
              <i class="panel-corner" />
              <PanelTitle title="各流程类型漏斗" sub="running / approved / rejected" />
              <ChartBox :empty="!approval?.funnel?.length">
                <v-chart :option="funnelOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="各类型平均办理时长" :sub="rangeHint" />
              <ChartBox :empty="!approval?.typeEfficiency?.length">
                <v-chart :option="approvalTypeOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="待办积压时长分布" sub="backlog age" />
              <ChartBox :empty="!approval?.pendingAge?.some(i => i.value)">
                <v-chart :option="pendingAgeOption" autoresize />
              </ChartBox>
            </article>
          </template>
        </section>

        <!-- ============ attendance：考勤专项 / 我的考勤 ============ -->
        <!-- 屏 3 同为四行：KPI + 趋势 / 构成 / 明细 + 异常趋势 -->
        <section v-show="activeKey === 'attendance'" class="panel-grid rows-4">
          <!-- 个人版 · 我的考勤 -->
          <template v-if="isPersonal">
            <div class="kpi-row" :class="{ five: kpiOf(attendance).length > 4 }">
              <article v-for="item in kpiOf(attendance)" :key="item.key" class="kpi-card" :class="kpiTone(item)">
                <span class="kpi-icon"><el-icon><component :is="kpiIcon(item)" /></el-icon></span>
                <div class="kpi-text">
                  <p class="kpi-label">{{ item.label }}</p>
                  <p class="kpi-value">
                    <CountTo :value="item.value" /><span v-if="item.unit" class="kpi-unit">{{ item.unit }}</span>
                  </p>
                </div>
                <i class="kpi-sweep" />
              </article>
            </div>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="我的出勤率趋势" :sub="rangeHint" />
              <ChartBox :empty="!attendance?.trend?.length">
                <v-chart :option="monthlyOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="我的考勤构成" sub="my attendance status" />
              <ChartBox :empty="!attendance?.statusDistribution?.some(i => i.value)">
                <v-chart :option="myAttendStatusOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-3 feed-panel">
              <i class="panel-corner" />
              <PanelTitle title="我最近的考勤记录" sub="my recent records" />
              <div class="feed-viewport">
                <div
                  class="feed-track" :class="{ 'is-scroll': (attendance?.recentRecords?.length || 0) > 4 }"
                  :style="{ animationDuration: recordScrollDuration }"
                >
                  <p v-if="!attendance?.recentRecords?.length" class="feed-empty">暂无考勤记录</p>
                  <div v-for="(item, index) in recordRows" :key="`${index}-${item.label}`" class="feed-item record-item">
                    <span class="feed-time">{{ item.label }}</span>
                    <span class="feed-status" :style="{ color: attendStatusColor(item) }">{{ item.statusName }}</span>
                  </div>
                </div>
              </div>
            </article>

            <article class="panel span-3">
              <i class="panel-corner" />
              <PanelTitle title="我的异常考勤趋势" :sub="rangeHint" />
              <ChartBox :empty="!attendance?.exceptTrend?.length">
                <v-chart :option="exceptTrendOption" autoresize />
              </ChartBox>
            </article>
          </template>

          <!-- 组织 / 部门版 · 考勤专项 -->
          <template v-else>
            <div class="kpi-row" :class="{ five: kpiOf(attendance).length > 4 }">
              <article v-for="item in kpiOf(attendance)" :key="item.key" class="kpi-card" :class="kpiTone(item)">
                <span class="kpi-icon"><el-icon><component :is="kpiIcon(item)" /></el-icon></span>
                <div class="kpi-text">
                  <p class="kpi-label">{{ item.label }}</p>
                  <p class="kpi-value">
                    <CountTo :value="item.value" /><span v-if="item.unit" class="kpi-unit">{{ item.unit }}</span>
                  </p>
                </div>
                <i class="kpi-sweep" />
              </article>
            </div>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="部门出勤率排行" sub="last 30 days" />
              <ChartBox :empty="!attendance?.deptAttendance?.length">
                <v-chart :option="deptAttendanceOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="考勤构成" sub="attendance status" />
              <ChartBox :empty="!hasAttendanceRecords">
                <v-chart :option="attendancePieOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-3">
              <i class="panel-corner" />
              <PanelTitle title="出勤率趋势" :sub="rangeHint" />
              <ChartBox :empty="!attendance?.trend?.length">
                <v-chart :option="monthlyOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel span-2">
              <i class="panel-corner" />
              <PanelTitle title="异常考勤趋势" :sub="rangeHint" />
              <ChartBox :empty="!attendance?.exceptTrend?.length">
                <v-chart :option="exceptTrendOption" autoresize />
              </ChartBox>
            </article>

            <article class="panel">
              <i class="panel-corner" />
              <PanelTitle title="部门加班时长排行" :sub="rangeHint" />
              <ChartBox :empty="!attendance?.deptOvertime?.length">
                <v-chart :option="deptOvertimeOption" autoresize />
              </ChartBox>
            </article>
          </template>
        </section>

        <!-- ============ ai：AI 使用监控 / 我的 AI 使用 ============ -->
        <!-- 屏 4 三行：KPI + 调用量/模式占比 + 能力占比/能力表现，行数与内容一致不空行 -->
        <section v-show="activeKey === 'ai'" class="panel-grid">
          <div class="kpi-row" :class="{ five: kpiOf(ai).length > 4 }">
            <article v-for="item in kpiOf(ai)" :key="item.key" class="kpi-card" :class="kpiTone(item)">
              <span class="kpi-icon"><el-icon><component :is="kpiIcon(item)" /></el-icon></span>
              <div class="kpi-text">
                <p class="kpi-label">{{ item.label }}</p>
                <p class="kpi-value">
                  <CountTo :value="item.value" /><span v-if="item.unit" class="kpi-unit">{{ item.unit }}</span>
                </p>
              </div>
              <i class="kpi-sweep" />
            </article>
          </div>

          <article class="panel span-2">
            <i class="panel-corner" />
            <PanelTitle :title="isPersonal ? '我的 AI 调用量' : 'AI 调用量'" :sub="rangeHint" />
            <ChartBox :empty="!ai?.trend?.length">
              <v-chart :option="aiTrendOption" autoresize />
            </ChartBox>
          </article>

          <article class="panel">
            <i class="panel-corner" />
            <PanelTitle title="会话模式分布" sub="conversation modes" />
            <div class="mode-list compact">
              <p v-if="!ai?.modes?.length" class="feed-empty">暂无会话记录</p>
              <div
                v-for="(item, index) in ai?.modes || []" :key="item.name" class="mode-item"
                :title="`${item.name}：${item.value} 次`"
              >
                <span class="mode-rank">{{ index + 1 }}</span>
                <span class="mode-name">{{ item.name }}</span>
                <span class="mode-value">{{ item.percent }}%</span>
                <span class="mode-bar"><i :style="{ width: (item.percent || 0) + '%' }" /></span>
              </div>
            </div>
          </article>

          <article class="panel">
            <i class="panel-corner" />
            <PanelTitle :title="isPersonal ? '我常用的能力' : '各能力使用占比'" :sub="rangeHint" />
            <ChartBox :empty="!ai?.capabilities?.length">
              <v-chart :option="aiCapabilityOption" autoresize />
            </ChartBox>
          </article>

          <article class="panel span-2">
            <i class="panel-corner" />
            <PanelTitle title="能力表现：耗时 vs 成功率" :sub="rangeHint" />
            <ChartBox :empty="!ai?.capabilityPerf?.length">
              <v-chart :option="capabilityPerfOption" autoresize />
            </ChartBox>
          </article>
        </section>

        <!-- ============ governance：系统治理（仅全公司范围） ============ -->
        <!-- 屏 5 四行：KPI + 操作量 / 账号构成 + 角色 / 编制 / 活跃趋势 + 模块排行 / 沉默账号 -->
        <section v-show="activeKey === 'governance'" class="panel-grid rows-4">
          <div class="kpi-row" :class="{ five: kpiOf(governance).length > 4 }">
            <article v-for="item in kpiOf(governance)" :key="item.key" class="kpi-card" :class="kpiTone(item)">
              <span class="kpi-icon"><el-icon><component :is="kpiIcon(item)" /></el-icon></span>
              <div class="kpi-text">
                <p class="kpi-label">{{ item.label }}</p>
                <p class="kpi-value">
                  <CountTo :value="item.value" /><span v-if="item.unit" class="kpi-unit">{{ item.unit }}</span>
                </p>
              </div>
              <i class="kpi-sweep" />
            </article>
          </div>

          <article class="panel span-2">
            <i class="panel-corner" />
            <PanelTitle title="系统操作量" :sub="rangeHint" />
            <ChartBox :empty="!governance?.operationTrend?.length">
              <v-chart :option="governanceTrendOption" autoresize />
            </ChartBox>
          </article>

          <article class="panel">
            <i class="panel-corner" />
            <PanelTitle title="账号状态构成" sub="account status" />
            <ChartBox :empty="!governance?.accountStatus?.length">
              <v-chart :option="governanceAccountOption" autoresize />
            </ChartBox>
          </article>

          <article class="panel">
            <i class="panel-corner" />
            <PanelTitle title="角色分布" sub="by role" />
            <ChartBox :empty="!governance?.roleDistribution?.length">
              <v-chart :option="governanceRoleOption" autoresize />
            </ChartBox>
          </article>

          <article class="panel">
            <i class="panel-corner" />
            <PanelTitle title="各部门编制" sub="headcount by dept" />
            <ChartBox :empty="!governance?.deptHeadcount?.length">
              <v-chart :option="governanceDeptOption" autoresize />
            </ChartBox>
          </article>

          <article class="panel">
            <i class="panel-corner" />
            <PanelTitle title="活跃用户趋势" :sub="rangeHint" />
            <ChartBox :empty="!governance?.loginTrend?.length">
              <v-chart :option="governanceLoginOption" autoresize />
            </ChartBox>
          </article>

          <article class="panel span-2">
            <i class="panel-corner" />
            <PanelTitle title="模块操作量排行" sub="module usage" />
            <div class="mode-list tight">
              <p v-if="!governance?.moduleDistribution?.length" class="feed-empty">暂无操作记录</p>
              <div v-for="(item, index) in governance?.moduleDistribution || []" :key="item.name" class="mode-item">
                <span class="mode-rank">{{ index + 1 }}</span>
                <span class="mode-name">{{ item.name }}</span>
                <span class="mode-bar">
                  <i :style="{ width: moduleWidth(item) + '%' }" />
                </span>
                <span class="mode-value">{{ item.value }}</span>
              </div>
            </div>
          </article>

          <!-- 长期未登录账号：名单与文案都由后端算好，前端只渲染 -->
          <article class="panel">
            <i class="panel-corner" />
            <PanelTitle title="长期未登录账号" sub="idle accounts over 30 days" />
            <div class="mode-list plain tight">
              <p v-if="!governance?.silentUsers?.length" class="feed-empty">暂无长期未登录账号</p>
              <div v-for="(item, index) in governance?.silentUsers || []" :key="item.name" class="mode-item">
                <span class="mode-rank">{{ index + 1 }}</span>
                <span class="mode-name">{{ item.name }}</span>
                <span class="mode-value">{{ item.idleText }}</span>
              </div>
            </div>
          </article>
        </section>
      </main>

      <!-- 底部导航：屏列表由后端下发 -->
      <p v-if="error" class="screen-error">{{ error }}</p>
        </div>
      </div>
    </div>

    <!-- 屏导航固定在视口底部：运营总览是长屏，跟着内容滚走就切不了屏了 -->
    <footer class="screen-nav">
      <div class="nav-list">
        <button
          v-for="tab in tabs" :key="tab.key" type="button"
          :class="['nav-item', { active: activeKey === tab.key }]"
          @click="switchTo(tab.key)"
        >
          <el-icon class="nav-icon"><component :is="tabIcon(tab.key)" /></el-icon>
          <span class="nav-label">{{ tab.label }}</span>
        </button>
      </div>
      <div class="nav-meta">
        <span>{{ scopeLabel }}</span>
        <span class="nav-meta-sep" />
        <span>数据每 30 秒自动刷新</span>
        <span class="nav-meta-sep" />
        <span>最后更新 {{ lastUpdated }}</span>
      </div>
    </footer>
  </div>
</template>

<script setup>
// 说明：本页所有指标（百分比、平均时长、中文名）都由后端 /api/screen/* 算好，
// 前端只做渲染，不再二次计算 —— 符合项目「业务逻辑全部在后端」的约定。
// 角色差异同样由后端 /api/screen/profile 裁定（view: ORG / DEPT / SELF），
// 前端不判断「是不是管理员」，只按 view 选择版式。
import { computed, onBeforeUnmount, onMounted, ref, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { use, registerMap } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, LineChart, PieChart, HeatmapChart, MapChart, LinesChart, EffectScatterChart } from 'echarts/charts'
import {
  GridComponent, TooltipComponent, LegendComponent, VisualMapComponent, GraphicComponent, GeoComponent,
  PolarComponent
} from 'echarts/components'
import VChart from 'vue-echarts'
import {
  FullScreen, Back, Odometer, DocumentChecked, TrendCharts, User, Files, Timer, Warning, CircleClose,
  CircleCheck, Clock, DataLine, MagicStick, Message, Setting
} from '@element-plus/icons-vue'
import ChartBox from './components/ChartBox.vue'
import PanelTitle from './components/PanelTitle.vue'
import CountTo from './components/CountTo.vue'
import ScreenBoot from './components/ScreenBoot.vue'
import ScreenCore from './components/ScreenCore.vue'
import {
  screenProfileApi, screenOverviewApi, screenApprovalApi, screenAttendanceApi, screenAiApi,
  screenGovernanceApi, screenStreamApi
} from '@/api/screen'

use([
  CanvasRenderer, BarChart, LineChart, PieChart, HeatmapChart, MapChart, LinesChart, EffectScatterChart,
  GridComponent, TooltipComponent, LegendComponent, VisualMapComponent, GraphicComponent, GeoComponent,
  PolarComponent
])

/**
 * 中国地图 GeoJSON 有五百多 KB，放在 public 里当静态资源按需拉取：
 * 既不进打包产物，也不拖慢首屏。加载完成前 mapReady 为 false，
 * 地图面板走「暂无数据」占位，而不是画一张没有轮廓的空图。
 */
const mapReady = ref(false)
async function loadMap() {
  try {
    const base = import.meta.env.BASE_URL || '/'
    const response = await fetch(`${base}map/china.json`)
    if (!response.ok) throw new Error(`geo ${response.status}`)
    registerMap('china', await response.json())
    mapReady.value = true
  } catch {
    mapReady.value = false
  }
}

const STAGE_W = 1920
const STAGE_H = 1080

/* ── 大屏配色 ──
   ECharts 的配置项不接受 var()，所以把 index.scss 里 --scr-* 的 RGB 通道串
   在运行时拼成具体色值。四个主题共用同一套色名，换主题只改 scss 里的变量。
   scrC('primary')        → 'rgb(56, 182, 255)'
   scrA('primary', .45)   → 'rgba(56, 182, 255, .45)' */
function scrVar(name) {
  const v = getComputedStyle(document.documentElement)
    .getPropertyValue(`--scr-${name}-rgb`).trim()
  return v || '56 182 255'
}
function scrC(name) {
  return `rgb(${scrVar(name).split(/[\s,]+/).join(', ')})`
}
function scrA(name, alpha = 1) {
  return `rgba(${scrVar(name).split(/[\s,]+/).join(', ')}, ${alpha})`
}

const router = useRouter()

/** 返回工作台：直接打开大屏（无浏览历史）时回首页，否则按历史回退 */
const goBack = () => {
  const back = window.history.state?.back
  if (back && back !== router.currentRoute.value.fullPath) router.back()
  else router.push('/dashboard')
}

/** 屏图标映射（纯展示配置，与后端 tabs 的 key 对应） */
const TAB_ICONS = {
  overview: Odometer,
  approval: DocumentChecked,
  attendance: Clock,
  ai: MagicStick,
  governance: Setting
}

function tabIcon(key) {
  return TAB_ICONS[key] || Odometer
}

// ==================== 视图与数据 ====================

const profile = ref(null)
const activeKey = ref('overview')
const overview = ref(null)
const approval = ref(null)
const attendance = ref(null)
const ai = ref(null)
const governance = ref(null)
const stream = ref([])
const error = ref('')
const lastUpdated = ref('--')
const isFullscreen = ref(false)
const nowTime = ref('--:--:--')
const nowDate = ref('')
const nowWeek = ref('')
const scale = ref(1)
/** 舞台与滚动容器：舞台被 scale 过，真实高度只能从未缩放的 offsetHeight 上量 */
const stageEl = ref(null)
const scrollEl = ref(null)
/** 舞台未缩放高度：切屏与数据刷新都会改变它，交给 ResizeObserver 跟着变 */
const stageHeight = ref(STAGE_H)
/** 时间维度：初始留空 → 后端按默认维度返回，随后用返回的 range.key 回写，避免两处各写一个默认值 */
const rangeKey = ref('')

const view = computed(() => profile.value?.view || '')
const isPersonal = computed(() => view.value === 'SELF')
/** 是否加载并显示「系统治理」屏：完全由后端下发的 tabs 决定，前端不判断角色 */
const hasGovernanceTab = computed(() => tabs.value.some(t => t.key === 'governance'))
const tabs = computed(() => profile.value?.tabs || [])
const screenTitle = computed(() => profile.value?.title || '数据大屏')
const screenSubtitle = computed(() => profile.value?.subtitle || '')
const scopeLabel = computed(() => profile.value?.scopeLabel || '')
const currentUser = computed(() => profile.value?.user || {})
/** 可选时间维度由后端下发（key/label/hint），前端不写死选项 */
const ranges = computed(() => profile.value?.ranges || [])
/** 当前生效的时间窗口说明，取任意一个已加载接口返回的 range（各屏一致） */
const rangeMeta = computed(() =>
  overview.value?.range || approval.value?.range || attendance.value?.range || ai.value?.range || null
)
const rangeHint = computed(() => rangeMeta.value?.hint || '')

/** 舞台只固定宽度：高度由内容决定，内容超过一屏时由外层滚动容器接管 */
const stageStyle = computed(() => ({
  width: `${STAGE_W}px`,
  transform: `translateX(-50%) scale(${scale.value})`
}))

/** 缩放后的可视高度：舞台是绝对定位的，滚动容器要靠这个值撑出滚动区域 */
const canvasStyle = computed(() => ({
  height: `${Math.round(stageHeight.value * scale.value)}px`
}))

async function loadProfile() {
  profile.value = await screenProfileApi()
  const list = profile.value?.tabs || []
  if (list.length && !list.some(t => t.key === activeKey.value)) {
    activeKey.value = list[0].key
  }
}

async function loadAll() {
  const range = rangeKey.value || undefined
  try {
    const [o, ap, at, a] = await Promise.all([
      screenOverviewApi(range), screenApprovalApi(range), screenAttendanceApi(range), screenAiApi(range)
    ])
    overview.value = o
    approval.value = ap
    attendance.value = at
    ai.value = a
    // 用后端实际生效的维度回写选中项，保证界面与数据口径一致
    if (o?.range?.key) rangeKey.value = o.range.key
    error.value = ''
    lastUpdated.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  } catch (e) {
    error.value = e?.message || '大屏数据加载失败，请确认已开启「数据大屏」查看权限'
  }
}

async function loadGovernance() {
  try {
    governance.value = await screenGovernanceApi(rangeKey.value || undefined)
  } catch {
    governance.value = null
  }
}

/** 切换时间维度：重新拉取所有聚合屏（后端负责换算窗口与趋势粒度） */
function pickRange(key) {
  if (key === rangeKey.value) return
  rangeKey.value = key
  if (hasGovernanceTab.value) loadGovernance()
  loadAll()
}

async function loadStream() {
  try {
    stream.value = await screenStreamApi(20)
  } catch {
    // 流水加载失败不打扰整个大屏，保留上一次数据
  }
}

// ==================== 屏切换 / 全屏 / 缩放 ====================

function switchTo(key) {
  activeKey.value = key
  // 上一屏滚到一半时切屏会直接落在中间，回到顶部再重新量一次高度
  if (scrollEl.value) scrollEl.value.scrollTop = 0
  nextTick(() => {
    syncStageHeight()
    // 隐藏的图表从 display:none 恢复后需要一次重绘
    window.dispatchEvent(new Event('resize'))
  })
}

async function toggleFullscreen() {
  try {
    if (document.fullscreenElement) await document.exitFullscreen()
    else await document.documentElement.requestFullscreen()
  } catch {
    /* 浏览器拒绝全屏请求时忽略 */
  }
}

function syncFullscreen() {
  isFullscreen.value = !!document.fullscreenElement
}

function resizeStage() {
  // 只按宽度缩放：高度不再压成一屏，超出的部分交给滚动容器
  scale.value = window.innerWidth / STAGE_W
  syncStageHeight()
}

/** 量一次舞台真实高度（未缩放），滚动区域高度 = 该值 × 缩放比 */
function syncStageHeight() {
  const height = stageEl.value?.offsetHeight
  if (height) stageHeight.value = height
}

let stageObserver = null

function tickClock() {
  const now = new Date()
  nowTime.value = now.toLocaleTimeString('zh-CN', { hour12: false })
  const week = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六'][now.getDay()]
  nowWeek.value = week
  nowDate.value = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
}

let refreshTimer
let streamTimer
let clockTimer

onMounted(async () => {
  resizeStage()
  tickClock()
  // 地图 GeoJSON 与接口并行加载，不拖慢首屏
  loadMap()
  try {
    await loadProfile()
    await loadAll()
    if (hasGovernanceTab.value) await loadGovernance()
  } catch (e) {
    error.value = e?.message || '大屏初始化失败'
  }
  loadStream()
  refreshTimer = setInterval(() => {
    loadAll()
    if (hasGovernanceTab.value) loadGovernance()
  }, 30000)
  streamTimer = setInterval(loadStream, 5000)
  clockTimer = setInterval(tickClock, 1000)
  // 屏切换、数据刷新都会改变舞台高度，用 ResizeObserver 持续跟着，避免滚动区域算错
  if (stageEl.value && typeof ResizeObserver !== 'undefined') {
    stageObserver = new ResizeObserver(syncStageHeight)
    stageObserver.observe(stageEl.value)
  }
  window.addEventListener('resize', resizeStage)
  document.addEventListener('fullscreenchange', syncFullscreen)
})

onBeforeUnmount(() => {
  stageObserver?.disconnect()
  clearInterval(refreshTimer)
  clearInterval(streamTimer)
  clearInterval(clockTimer)
  window.removeEventListener('resize', resizeStage)
  document.removeEventListener('fullscreenchange', syncFullscreen)
})

// ==================== KPI 卡片 ====================
// 指标的 key / label / value / unit / state 全部由后端下发（标题里的时间范围也是后端拼好的），
// 前端只维护「key → 图标、配色」这一层展示映射，不参与指标口径与阈值的判断。

/** key → 图标 + 配色：展示映射，没有业务含义 */
const KPI_STYLE = {
  headcount: { icon: User, tone: 'blue' },
  attendRate: { icon: Odometer, tone: 'green' },
  pendingProcess: { icon: Files, tone: 'amber' },
  started: { icon: TrendCharts, tone: 'cyan' },
  startedInRange: { icon: TrendCharts, tone: 'cyan' },
  myRunning: { icon: Files, tone: 'amber' },
  myFinished: { icon: CircleCheck, tone: 'green' },
  myTotal: { icon: TrendCharts, tone: 'blue' },
  backlog: { icon: Files, tone: 'amber' },
  avgHours: { icon: Timer, tone: 'blue' },
  overdueTasks: { icon: Warning, tone: 'red' },
  rejectRate: { icon: CircleClose, tone: 'red' },
  myPending: { icon: Files, tone: 'amber' },
  myOverdue: { icon: Warning, tone: 'red' },
  myHandled: { icon: CircleCheck, tone: 'green' },
  myAvgHours: { icon: Timer, tone: 'cyan' },
  normalRate: { icon: Odometer, tone: 'green' },
  late: { icon: Clock, tone: 'amber' },
  early: { icon: Timer, tone: 'amber' },
  absenteeism: { icon: Warning, tone: 'red' },
  overtimeHours: { icon: TrendCharts, tone: 'cyan' },
  calls: { icon: MagicStick, tone: 'blue' },
  successRate: { icon: CircleCheck, tone: 'green' },
  avgMs: { icon: Timer, tone: 'cyan' },
  tokens: { icon: DataLine, tone: 'purple' },
  asks: { icon: Message, tone: 'gray' },
  userTotal: { icon: User, tone: 'blue' },
  officeUsers: { icon: CircleCheck, tone: 'green' },
  todayLogins: { icon: Clock, tone: 'cyan' },
  disabledAccounts: { icon: Warning, tone: 'red' }
}

/** 后端判定的异常状态优先于默认配色 */
const STATE_TONE = { ok: 'green', warn: 'amber', danger: 'red' }

/**
 * 取后端下发的 KPI 数组。
 *
 * <p>注意：模板里 ref 会被自动解包，{@code kpiOf(overview)} 传进来的是「数据对象或 null」，
 * 而不是 ref，所以这里两种形态都要兼容 —— 之前只按 ref 取 .value，首帧数据还没到时
 * source 为 null 会直接抛错，整页渲染失败变全黑。</p>
 */
function kpiOf(source) {
  const data = source?.__v_isRef ? source.value : source
  return data?.kpi || []
}

function kpiIcon(item) {
  return KPI_STYLE[item.key]?.icon || DataLine
}

function kpiTone(item) {
  return STATE_TONE[item.state] || KPI_STYLE[item.key]?.tone || 'blue'
}

/** 进入大屏的 HUD 载入动画：与首屏数据加载并行，可点击跳过 */
const booting = ref(true)

/** 主视觉核心：中央取在岗人数，柱群取部门办结效率（后端已算好，前端不重算） */
const coreValue = computed(() => overview.value?.summary?.headcount ?? 0)
const coreBars = computed(() =>
  (overview.value?.deptEfficiency || []).slice(0, 6).map(i => ({ name: i.name, value: i.value }))
)

/** 中枢左栏：直接用后端下发的 KPI，前端只决定展示几条 */
const coreVitals = computed(() => kpiOf(overview.value).slice(0, 5))
/** 中枢右栏：流程类型分布 Top6（与中间的部门效率柱群不是同一份数据，不重复） */
const coreTypes = computed(() => (overview.value?.typeDistribution || []).slice(0, 6))
/** 条形长度按本组最大值归一到 0~100%：纯展示映射，不参与指标口径 */
function coreTypeWidth(value) {
  const max = Math.max(1, ...coreTypes.value.map(i => Number(i.value) || 0))
  return `${Math.max(6, Math.round((Number(value) || 0) / max * 100))}%`
}

/** 个人版主视觉柱群：用「我发起流程的状态构成」，与组织版的部门效率区分开 */
const myCoreBars = computed(() =>
  (overview.value?.statusDistribution || []).slice(0, 5).map(i => ({ name: i.name, value: i.value }))
)


// ==================== ECharts 通用主题 ====================

const tooltip = {
  trigger: 'axis',
  backgroundColor: scrA('panel', .95),
  borderColor: scrA('accent', .5),
  textStyle: { color: scrC('text'), fontSize: 13 },
  axisPointer: { lineStyle: { color: scrA('accent', .45) } }
}
const axisCommon = {
  axisLine: { lineStyle: { color: scrA('accent', .3) } },
  axisTick: { show: false },
  axisLabel: { color: scrC('text-3'), fontSize: 12 },
  splitLine: { lineStyle: { color: scrA('accent', .12) } }
}
const pieTooltip = { ...tooltip, trigger: 'item', axisPointer: undefined }
const legend = { bottom: 2, left: 'center', itemWidth: 10, itemHeight: 10, icon: 'circle', textStyle: { color: scrC('text-2'), fontSize: 12 } }
/**
 * 全局图表色板：统一收敛到暗蓝科技色阶。
 * 之前用 mint/warn/danger 的亮绿亮黄亮红，在大屏上像色块拼贴、很跳；
 * 现在改成同一色相的蓝→青渐变，既保留多系列可区分，又和深色主题融为一体。
 */
const SCREEN_COLORS = [
  scrC('primary'),                    // 主蓝
  scrC('accent'),                     // 青
  '#6aa5c9',                          // 雾蓝
  '#5b8def',                          // 亮蓝
  '#8a9fd4',                          // 灰蓝紫
  '#4d7fc7'                           // 深蓝
]

/** 横向柱状通用配置（排行类图表复用） */
function rankBarOption(rows, nameKey, valueKey, colors, suffix = '') {
  const list = [...rows].reverse()
  return {
    tooltip: { ...tooltip, formatter: p => `${p[0].name}<br/>${p[0].value}${suffix}` },
    grid: { left: 8, right: 56, top: 16, bottom: 12, containLabel: true },
    xAxis: { type: 'value', minInterval: 1, ...axisCommon },
    yAxis: { type: 'category', data: list.map(i => i[nameKey]), ...axisCommon, splitLine: { show: false } },
    series: [{
      type: 'bar', barMaxWidth: 16, data: list.map(i => i[valueKey]),
      showBackground: true,
      backgroundStyle: { color: scrA('primary', .08), borderRadius: 6 },
      itemStyle: {
        borderRadius: [0, 6, 6, 0],
        shadowColor: scrA('primary', .4), shadowBlur: 10,
        color: { type: 'linear', x: 0, y: 0, x2: 1, y2: 0, colorStops: [{ offset: 0, color: colors[0] }, { offset: 1, color: colors[1] }] }
      },
      label: { show: true, position: 'right', color: scrC('text-2'), fontSize: 12, formatter: `{c}${suffix}` }
    }]
  }
}

/** 环形图通用配置（含外圈刻度装饰，纯视觉） */
function ringOption(rows, nameKey = 'name', valueKey = 'value', center = ['32%', '52%']) {
  const names = rows.map(i => i[nameKey])
  return {
    color: SCREEN_COLORS,
    tooltip: pieTooltip,
    legend: {
      top: 'middle', right: 10, orient: 'vertical', itemGap: 13, icon: 'circle',
      itemWidth: 9, itemHeight: 9, textStyle: { color: scrC('text-2'), fontSize: 12 },
      data: names
    },
    series: [
      {
        type: 'pie', radius: ['48%', '68%'], center,
        itemStyle: { borderColor: scrA('panel', .92), borderWidth: 3, borderRadius: 6 },
        label: { show: false },
        labelLine: { show: false },
        emphasis: { scale: true, scaleSize: 8, itemStyle: { shadowBlur: 18, shadowColor: scrA('primary', .7) } },
        data: rows.map(i => ({ name: i[nameKey], value: i[valueKey] }))
      },
      {
        type: 'pie', radius: ['74%', '75.5%'], center, silent: true, animation: false,
        tooltip: { show: false }, label: { show: false }, labelLine: { show: false },
        itemStyle: { color: scrA('accent', .25) },
        data: rows.map(() => ({ name: '', value: 1 }))
      }
    ]
  }
}

// ==================== 屏 1 图表 ====================

const overviewTrendLabels = computed(() => (overview.value?.trend || []).map(i => i.label))

const overviewTrendOption = computed(() => {
  const rows = overview.value?.trend || []
  return {
    color: [SCREEN_COLORS[0], SCREEN_COLORS[1]],
    tooltip,
    legend: { ...legend, bottom: 0 },
    grid: { left: 8, right: 16, top: 34, bottom: 30, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.label), boundaryGap: false, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: [
      {
        name: '发起', type: 'line', smooth: true, showSymbol: false, symbol: 'circle', symbolSize: 7,
        data: rows.map(i => i.started),
        lineStyle: { width: 2.4, shadowColor: scrA('primary', .85), shadowBlur: 14, shadowOffsetY: 4 },
        areaStyle: {
          color: {
            type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [{ offset: 0, color: scrA('primary', .42) }, { offset: 1, color: scrA('primary', 0) }]
          }
        }
      },
      {
        name: '办结', type: 'line', smooth: true, showSymbol: false, symbol: 'circle', symbolSize: 7,
        data: rows.map(i => i.finished),
        lineStyle: { width: 2.4, shadowColor: scrA('mint', .75), shadowBlur: 14, shadowOffsetY: 4 },
        areaStyle: {
          color: {
            type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [{ offset: 0, color: scrA('mint', .3) }, { offset: 1, color: scrA('mint', 0) }]
          }
        }
      }
    ]
  }
})

/**
 * 流程类型分布：环形图居中、外圈引出线标签（名称 + 占比）、底部横向图例。
 * 类型有 8 个，SCREEN_COLORS 只有 6 个颜色，这里单独排一组主题色阶。
 */
const TYPE_DONUT_COLORS = [
  scrC('primary'), scrC('mint'), scrC('warn'), scrC('danger'),
  scrC('violet'), scrC('accent'), scrC('deep'), scrC('grid')
]

const overviewTypeOption = computed(() => {
  const rows = overview.value?.typeDistribution || []
  return {
    color: TYPE_DONUT_COLORS,
    tooltip: pieTooltip,
    legend: {
      bottom: 0, left: 'center', icon: 'roundRect', itemWidth: 10, itemHeight: 10,
      itemGap: 12, textStyle: { color: scrC('text-2'), fontSize: 12 }
    },
    series: [{
      type: 'pie',
      radius: ['38%', '60%'],
      center: ['50%', '44%'],
      avoidLabelOverlap: true,
      itemStyle: { borderColor: scrA('panel', .92), borderWidth: 2 },
      label: {
        show: true, color: scrC('text-2'), fontSize: 12, lineHeight: 16,
        formatter: '{b}\n{d}%'
      },
      labelLine: { show: true, length: 12, length2: 14, lineStyle: { color: scrC('text-3') } },
      emphasis: { scale: true, scaleSize: 6, itemStyle: { shadowBlur: 18, shadowColor: scrA('primary', .7) } },
      data: rows.map(i => ({ name: i.name, value: i.value }))
    }]
  }
})

// ==================== 屏 1 · 地图区 ====================
// 中间一张全国分布图，左右各挂两块图表。原有面板一个没动，全部排在地图区下方，
// 运营总览因此从「挤在一屏里」变成可以向下滚动的长屏。

const regionRows = computed(() => overview.value?.regionDistribution?.items || [])
/** 只有个人版才有：我所在的地区，地图上单独把这个点标出来 */
const selfRegion = computed(() => overview.value?.regionDistribution?.selfRegion || '')
/** 地图右栏排行：按在岗人数取前 8 个地区（排序只改展示顺序，数值口径仍是后端算的） */
const regionRankRows = computed(() =>
  [...regionRows.value].sort((a, b) => (b.headcount || 0) - (a.headcount || 0)).slice(0, 8)
)
/** 排行条长度按本组最大值归一到 0~100%（纯展示映射） */
function regionWidth(value) {
  const max = Math.max(1, ...regionRankRows.value.map(i => Number(i.headcount) || 0))
  return `${Math.max(6, Math.round((Number(value) || 0) / max * 100))}%`
}
const typeStackRows = computed(() => overview.value?.typeStack?.series || [])
const attendStackRows = computed(() => overview.value?.attendComposition?.series || [])
const deptRankRows = computed(() => overview.value?.deptRank || [])
const myTypeRows = computed(() => overview.value?.typeDistribution || [])

/**
 * 省份中心点经纬度：只用于地图飞线/光点的落点，属于地图投影常量，不是业务数据。
 * 指标数值仍全部来自后端，这里只决定"光点画在哪儿"。
 */
const PROVINCE_CENTERS = {
  北京: [116.40, 39.90], 上海: [121.47, 31.23], 天津: [117.20, 39.08], 重庆: [106.55, 29.56],
  河北: [114.50, 38.04], 山西: [112.55, 37.87], 辽宁: [123.43, 41.80], 吉林: [125.32, 43.82],
  黑龙江: [126.53, 45.80], 江苏: [118.78, 32.04], 浙江: [120.15, 30.28], 安徽: [117.28, 31.86],
  福建: [119.30, 26.08], 江西: [115.89, 28.68], 山东: [117.00, 36.67], 河南: [113.62, 34.75],
  湖北: [114.30, 30.59], 湖南: [112.94, 28.23], 广东: [113.26, 23.13], 海南: [110.20, 20.02],
  四川: [104.07, 30.57], 贵州: [106.63, 26.65], 云南: [102.71, 25.04], 陕西: [108.94, 34.34],
  甘肃: [103.83, 36.06], 青海: [101.78, 36.62], 宁夏: [106.23, 38.49], 新疆: [87.62, 43.82],
  内蒙古: [111.75, 40.84], 西藏: [91.13, 29.65], 广西: [108.32, 22.82], 香港: [114.17, 22.32],
  澳门: [113.55, 22.20], 台湾: [121.51, 25.03]
}
function provinceCoord(name) {
  const key = String(name || '').replace(/(省|市|自治区|壮族|回族|维吾尔|特别行政区|自治州)/g, '')
  return PROVINCE_CENTERS[key] || null
}

/** 地图按在岗人数着色，hover 时带出该地区的流程口径（数值都来自后端） */
const regionMapOption = computed(() => {
  const rows = regionRows.value
  const max = rows.reduce((acc, item) => Math.max(acc, item.headcount || 0), 1)
  // 有坐标的地区才画光点与飞线；飞线以在岗人数最多的地区为中心向外辐射
  const points = rows.map(item => ({ ...item, coord: provinceCoord(item.name) })).filter(i => i.coord)
  const hub = [...points].sort((a, b) => (b.headcount || 0) - (a.headcount || 0))[0]
  const flights = hub ? points.filter(p => p !== hub).map(p => ({
    coords: [hub.coord, p.coord], value: p.headcount || 0
  })) : []
  return {
    tooltip: {
      trigger: 'item',
      backgroundColor: scrA('panel', .95),
      borderColor: scrA('accent', .5),
      textStyle: { color: scrC('text'), fontSize: 13 },
      formatter: (p) => {
        const item = rows.find(i => i.name === p.name)
        if (!item) return `${p.name}<br/>暂无数据`
        return `${p.name}<br/>在岗 ${item.headcount} 人<br/>发起 ${item.started} 单`
          + `<br/>在审 ${item.pending} 单<br/>办结 ${item.finished} 单`
      }
    },
    visualMap: {
      min: 0, max, left: 14, bottom: 14, itemWidth: 10, itemHeight: 66,
      text: ['高', '低'], textStyle: { color: scrC('text-3'), fontSize: 11 },
      inRange: { color: [scrA('primary', .16), scrA('primary', .92)] }
    },
    // geo 组件只提供坐标系，不画底图（底图仍由下面的 map series 绘制），
    // 这样飞线/光点才能和着色地图精确对齐
    geo: {
      map: 'china', roam: false, aspectScale: .78,
      layoutCenter: ['50%', '50%'], layoutSize: '120%',
      show: false, silent: true
    },
    series: [
      {
        // 又宽又矮的容器里地图只能按高度适配，撑到 120% 才不会显得小
        // （代价是版图最北/最南边缘各裁掉一点，与原来的 zoom 1.2 一致）
        type: 'map', map: 'china', roam: false, aspectScale: .78,
        layoutCenter: ['50%', '50%'], layoutSize: '120%',
        zlevel: 1,
        label: { show: false },
        itemStyle: {
          areaColor: scrA('deep', .3),
          borderColor: scrA('accent', .55), borderWidth: .8,
          shadowColor: scrA('primary', .45), shadowBlur: 12, shadowOffsetY: 6
        },
        emphasis: {
          label: { show: true, color: '#fff', fontSize: 12 },
          itemStyle: { areaColor: scrA('primary', .85) }
        },
        data: rows.map(item => ({
          name: item.name,
          value: item.headcount || 0,
          itemStyle: item.name === selfRegion.value
            ? { areaColor: scrA('warn', .85), borderColor: '#ffffff', borderWidth: 1.4 }
            : undefined
        }))
      },
      // 飞线：从在岗人数最多的地区辐射到其余地区，带发光尾迹
      {
        type: 'lines', coordinateSystem: 'geo', zlevel: 2, silent: true,
        effect: {
          show: true, period: 4, trailLength: .35,
          symbol: 'circle', symbolSize: 4,
          color: scrC('accent'), shadowBlur: 8, shadowColor: scrC('accent')
        },
        lineStyle: {
          color: scrA('accent', .45), width: 1.2,
          curveness: .28, opacity: .6
        },
        data: flights
      },
      // 涟漪光点：有数据的地区常亮呼吸，人数越多点越大
      {
        type: 'effectScatter', coordinateSystem: 'geo', zlevel: 3,
        rippleEffect: { brushType: 'stroke', scale: 3.5, period: 3.5 },
        symbolSize: (val) => 6 + Math.min(8, (val[2] || 0) / max * 8),
        itemStyle: { color: scrC('accent'), shadowBlur: 14, shadowColor: scrC('primary') },
        label: {
          show: true, formatter: '{b}', position: 'right', distance: 6,
          color: scrC('text'), fontSize: 11,
          textShadowColor: scrA('deep', .9), textShadowBlur: 6
        },
        data: points.map(item => ({
          name: item.name,
          value: [...item.coord, item.headcount || 0]
        }))
      }
    ]
  }
})

/** 堆叠柱通用配置：分类与序列名都由后端下发，前端只管配色和排版 */
function stackOption(source, colors) {
  const categories = source?.categories || []
  const series = source?.series || []
  return {
    color: colors,
    tooltip,
    legend: { ...legend, bottom: 0 },
    grid: { left: 8, right: 16, top: 30, bottom: 32, containLabel: true },
    xAxis: { type: 'category', data: categories, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: series.map((item, index) => ({
      name: item.name,
      type: 'bar',
      stack: 'total',
      barMaxWidth: 24,
      data: item.data || [],
      // 只给最上面那一段加圆角，中间段加圆角会露出缝
      itemStyle: index === series.length - 1 ? { borderRadius: [4, 4, 0, 0] } : {},
      emphasis: { focus: 'series' }
    }))
  }
}

/**
 * 径向堆叠柱：和直角堆叠柱同一份数据（类型 × 状态），换成极坐标后角度轴走类型、
 * 半径轴按状态堆叠，与页面里已有的直角堆叠柱区分开，圆心留一圈放合计值。
 * 入场按类型逐条从圆心长出来，常驻动效交给面板上的径向扫描光带。
 */
function radialStackOption(source, colors) {
  const categories = source?.categories || []
  const series = source?.series || []
  const total = series.reduce(
    (sum, item) => sum + (item.data || []).reduce((acc, v) => acc + (Number(v) || 0), 0), 0
  )
  // 半径轴顶到「最长的那一个类型」：柱子才能铺满外圈，数据量小的时候也不会缩在圆心
  const maxTotal = Math.max(
    1,
    ...categories.map((_, i) => series.reduce((sum, item) => sum + (Number((item.data || [])[i]) || 0), 0))
  )
  return {
    color: colors,
    tooltip: pieTooltip,
    legend: { ...legend, bottom: 0 },
    polar: { center: ['50%', '46%'], radius: ['22%', '74%'] },
    angleAxis: {
      type: 'category', data: categories, startAngle: 90, boundaryGap: true,
      axisLine: { lineStyle: { color: scrA('accent', .3) } },
      axisTick: { show: false },
      axisLabel: { color: scrC('text-3'), fontSize: 11, margin: 10 },
      splitLine: { show: true, lineStyle: { color: scrA('accent', .14) } }
    },
    radiusAxis: {
      type: 'value', minInterval: 1, max: maxTotal, splitNumber: 3,
      axisLine: { show: false }, axisTick: { show: false }, axisLabel: { show: false },
      splitLine: { lineStyle: { color: scrA('accent', .08) } }
    },
    graphic: [
      {
        type: 'text', left: 'center', top: '37%', silent: true,
        style: { text: String(total), fill: scrC('text'), fontSize: 22, fontWeight: 700, textAlign: 'center' }
      },
      {
        type: 'text', left: 'center', top: '47%', silent: true,
        style: { text: '流程合计', fill: scrC('text-3'), fontSize: 11, textAlign: 'center' }
      }
    ],
    animationDuration: 800,
    animationEasing: 'cubicOut',
    series: series.map((item, index) => ({
      name: item.name,
      type: 'bar',
      coordinateSystem: 'polar',
      stack: 'total',
      barMaxWidth: 34,
      data: item.data || [],
      // 逐条错峰入场：柱条一条一条从圆心长出来
      animationDelay: idx => idx * 90,
      itemStyle: index === series.length - 1 ? { borderRadius: [4, 4, 0, 0] } : {},
      emphasis: { focus: 'series' }
    }))
  }
}

const typeStackOption = computed(() =>
  stackOption(overview.value?.typeStack, [scrC('warn'), scrC('mint'), scrC('danger')])
)
/** 组织版用径向堆叠柱，个人版仍是直角堆叠柱，两边共用同一份后端数据 */
const typeRadialOption = computed(() =>
  radialStackOption(overview.value?.typeStack, [scrC('warn'), scrC('mint'), scrC('danger')])
)


const attendCompositionOption = computed(() =>
  stackOption(
    overview.value?.attendComposition,
    [scrC('mint'), scrC('warn'), scrC('violet'), scrC('primary'), scrC('danger')]
  )
)

/** 柱 + 折线组合：发起量走柱、办结量走折线，两者同量纲，不额外造指标 */
const flowComboOption = computed(() => {
  const rows = overview.value?.trend || []
  return {
    tooltip,
    legend: { ...legend, bottom: 0 },
    grid: { left: 8, right: 16, top: 30, bottom: 30, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.label), ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: [
      {
        name: '发起', type: 'bar', barMaxWidth: 18, data: rows.map(i => i.started),
        itemStyle: {
          borderRadius: [4, 4, 0, 0],
          color: {
            type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [{ offset: 0, color: scrA('primary', .95) }, { offset: 1, color: scrA('primary', .25) }]
          }
        }
      },
      {
        name: '办结', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
        data: rows.map(i => i.finished),
        lineStyle: { width: 2.4, shadowColor: scrA('mint', .75), shadowBlur: 12, shadowOffsetY: 4 },
        itemStyle: { color: scrC('mint') }
      }
    ]
  }
})

/** 部门流程量排行：横向条形，一眼看出哪个部门最忙 */
const deptRankOption = computed(() =>
  rankBarOption(deptRankRows.value, 'deptName', 'started', [scrC('primary'), scrC('mint')], ' 单')
)

/** 个人版没有部门维度，左列换成「我发起的流程类型」排行 */
const myTypeRankOption = computed(() =>
  rankBarOption(myTypeRows.value, 'name', 'value', [scrC('primary'), scrC('mint')], ' 单')
)

/** 多序列趋势：各部门办结量，取 TOP 几条与坐标轴补齐都由后端决定 */
const deptTrendOption = computed(() => {
  const source = overview.value?.deptTrend
  return {
    color: SCREEN_COLORS,
    tooltip,
    legend: { ...legend, bottom: 0 },
    grid: { left: 8, right: 16, top: 30, bottom: 30, containLabel: true },
    xAxis: {
      type: 'category', data: source?.labels || [], boundaryGap: false,
      ...axisCommon, splitLine: { show: false }
    },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: deptTrendSeries.value.map(item => ({
      name: item.name,
      type: 'line',
      smooth: true,
      showSymbol: false,
      symbol: 'circle',
      symbolSize: 6,
      data: item.data || [],
      lineStyle: { width: 2.2 }
    }))
  }
})

/**
 * 状态构成环形图：个人版与组织版共用，按状态语义固定配色。
 * 窄面板放不下竖向图例，所以图例改到底部横排。
 */
function statusRingOption(rows) {
  return {
    color: [scrC('warn'), scrC('mint'), scrC('danger'), scrC('text-3')],
    tooltip: pieTooltip,
    legend: {
      bottom: 0, left: 'center', icon: 'circle', itemWidth: 9, itemHeight: 9, itemGap: 10,
      textStyle: { color: scrC('text-2'), fontSize: 11 }
    },
    series: [
      {
        type: 'pie', radius: ['38%', '58%'], center: ['50%', '44%'],
        itemStyle: { borderColor: scrA('panel', .92), borderWidth: 3, borderRadius: 6 },
        label: { show: false }, labelLine: { show: false },
        emphasis: { scale: true, scaleSize: 8, itemStyle: { shadowBlur: 18, shadowColor: scrA('primary', .7) } },
        data: rows.map(i => ({ name: i.name, value: i.value }))
      },
      {
        type: 'pie', radius: ['66%', '67.5%'], center: ['50%', '44%'], silent: true, animation: false,
        tooltip: { show: false }, label: { show: false }, labelLine: { show: false },
        itemStyle: { color: scrA('accent', .25) },
        data: rows.map(() => ({ name: '', value: 1 }))
      }
    ]
  }
}

/** 个人版：我发起流程的状态构成 */
const myStatusOption = computed(() => statusRingOption(overview.value?.statusDistribution || []))

const deptEfficiencyOption = computed(() => {
  const rows = [...(overview.value?.deptEfficiency || [])].reverse()
  return {
    tooltip: { ...tooltip, formatter: p => `${p[0].name}<br/>平均 ${p[0].value} 小时办结` },
    grid: { left: 8, right: 60, top: 16, bottom: 12, containLabel: true },
    xAxis: { type: 'value', ...axisCommon },
    yAxis: { type: 'category', data: rows.map(i => i.deptName), ...axisCommon, splitLine: { show: false } },
    series: [{
      type: 'bar', barMaxWidth: 16, data: rows.map(i => i.avgHours),
      showBackground: true,
      backgroundStyle: { color: scrA('primary', .08), borderRadius: 6 },
      itemStyle: {
        borderRadius: [0, 6, 6, 0],
        shadowColor: scrA('primary', .45), shadowBlur: 10,
        color: { type: 'linear', x: 0, y: 0, x2: 1, y2: 0, colorStops: [{ offset: 0, color: scrC('deep') }, { offset: 1, color: scrC('primary') }] }
      },
      label: { show: true, position: 'right', color: scrC('text-2'), fontSize: 12, formatter: '{c} h' }
    }]
  }
})

// ==================== 屏 2 图表 ====================

const HEAT_BUCKETS = ['<4h', '4-12h', '12-24h', '24-72h', '>72h']

const heatmapOption = computed(() => {
  const rows = approval.value?.heatmap || []
  const keys = ['b1', 'b2', 'b3', 'b4', 'b5']
  const data = []
  let max = 0
  rows.forEach((row, rowIndex) => {
    keys.forEach((key, colIndex) => {
      const value = Number(row[key] || 0)
      if (value > max) max = value
      data.push([colIndex, rowIndex, value])
    })
  })
  return {
    tooltip: {
      backgroundColor: scrA('panel', .95), borderColor: scrA('accent', .5),
      textStyle: { color: scrC('text'), fontSize: 13 },
      formatter: p => `${rows[p.data[1]]?.deptName}<br/>${HEAT_BUCKETS[p.data[0]]}：${p.data[2]} 单`
    },
    grid: { left: 8, right: 16, top: 20, bottom: 56, containLabel: true },
    xAxis: { type: 'category', data: HEAT_BUCKETS, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'category', data: rows.map(i => i.deptName), ...axisCommon, splitLine: { show: false } },
    visualMap: {
      min: 0, max: Math.max(max, 1), calculable: true, orient: 'horizontal',
      left: 'center', bottom: 4, itemWidth: 12, itemHeight: 90,
      textStyle: { color: scrC('text-2'), fontSize: 12 },
      inRange: { color: [scrA('panel', .9), scrC('deep'), scrC('primary'), scrC('accent')] }
    },
    series: [{
      type: 'heatmap', data,
      label: { show: true, color: scrC('text'), fontSize: 12 },
      itemStyle: { borderColor: scrA('panel', .9), borderWidth: 2, borderRadius: 3 },
      emphasis: { itemStyle: { shadowBlur: 14, shadowColor: scrA('accent', .85) } }
    }]
  }
})

/**
 * 各流程类型状态对比：参考流动曲线面积图，三种状态各一条平滑曲线 + 渐变面积。
 * 横轴是流程类型（类别轴），曲线仍按类别平滑连接；数值都来自后端 funnel。
 */
const funnelOption = computed(() => {
  const rows = [...(approval.value?.funnel || [])].reverse()
  const states = [
    { name: '进行中', key: 'running', color: '#e6a23c' },
    { name: '已通过', key: 'approved', color: '#3fc9c2' },
    { name: '已驳回', key: 'rejected', color: '#6aa5c9' }
  ]
  return {
    color: states.map(s => s.color),
    tooltip: { ...tooltip, trigger: 'axis' },
    legend: { ...legend, bottom: 0 },
    grid: { left: 8, right: 16, top: 24, bottom: 26, containLabel: true },
    xAxis: {
      type: 'category', boundaryGap: false,
      data: rows.map(i => i.name), ...axisCommon, splitLine: { show: false }
    },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: states.map(state => ({
      name: state.name,
      type: 'line',
      smooth: true,
      symbol: 'emptyCircle', symbolSize: 5,
      lineStyle: { width: 2, color: state.color, shadowColor: state.color, shadowBlur: 8 },
      itemStyle: { color: state.color },
      areaStyle: {
        color: {
          type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [
            { offset: 0, color: state.color + '66' },
            { offset: 1, color: state.color + '05' }
          ]
        }
      },
      emphasis: { focus: 'series' },
      data: rows.map(i => i[state.key] || 0)
    }))
  }
})

const topApproverOption = computed(() => {
  const rows = [...(approval.value?.topApprovers || [])].reverse()
  return {
    tooltip: { ...tooltip, formatter: p => `${p[0].name}<br/>处理 ${p[0].value} 个任务` },
    grid: { left: 8, right: 46, top: 16, bottom: 12, containLabel: true },
    xAxis: { type: 'value', minInterval: 1, ...axisCommon },
    yAxis: { type: 'category', data: rows.map(i => i.approverName), ...axisCommon, splitLine: { show: false } },
    series: [{
      type: 'bar', barMaxWidth: 14, data: rows.map(i => i.handled),
      showBackground: true,
      backgroundStyle: { color: scrA('mint', .08), borderRadius: 6 },
      itemStyle: {
        borderRadius: [0, 6, 6, 0],
        shadowColor: scrA('mint', .4), shadowBlur: 10,
        color: { type: 'linear', x: 0, y: 0, x2: 1, y2: 0, colorStops: [{ offset: 0, color: scrA('mint', .6) }, { offset: 1, color: scrC('mint') }] }
      },
      label: { show: true, position: 'right', color: scrC('text-2'), fontSize: 12 }
    }]
  }
})

// ---- 个人版屏 2 图表 ----

const myDurationOption = computed(() => rankBarOption(
  approval.value?.durationDistribution || [], 'name', 'value', [scrC('deep'), scrC('primary')], ' 单'
))

const myTypeHandledOption = computed(() => ringOption(approval.value?.typeHandled || []))

/** 各流程类型平均办理时长：越长的越卡，横向排行最直观 */
const approvalTypeOption = computed(() => {
  const rows = [...(approval.value?.typeEfficiency || [])].reverse()
  return {
    tooltip: {
      ...tooltip,
      formatter: p => {
        const row = rows[p[0].dataIndex]
        return `${p[0].name}<br/>平均 ${p[0].value} 小时<br/>办结 ${row?.total ?? 0} 单`
      }
    },
    grid: { left: 8, right: 56, top: 16, bottom: 12, containLabel: true },
    xAxis: { type: 'value', ...axisCommon },
    yAxis: { type: 'category', data: rows.map(i => i.name), ...axisCommon, splitLine: { show: false } },
    series: [{
      type: 'bar', barMaxWidth: 16, data: rows.map(i => i.avgHours),
      showBackground: true,
      backgroundStyle: { color: scrA('primary', .08), borderRadius: 6 },
      itemStyle: {
        borderRadius: [0, 6, 6, 0],
        shadowColor: scrA('accent', .35), shadowBlur: 10,
        color: { type: 'linear', x: 0, y: 0, x2: 1, y2: 0, colorStops: [{ offset: 0, color: scrA('primary', .5) }, { offset: 1, color: scrC('accent') }] }
      },
      label: { show: true, position: 'right', color: scrC('text-2'), fontSize: 12, formatter: '{c} 小时' }
    }]
  }
})

/** 待办积压时长分布：存量在审流程已经压了多久，两版共用同一份下发结构 */
const pendingAgeOption = computed(() => rankBarOption(
  approval.value?.pendingAge || [], 'name', 'value', [scrC('deep'), '#6aa5c9'], ' 单'
))

/** 我的处理量趋势：与组织版的类型效率图位置对齐 */
const myHandledTrendOption = computed(() => {
  const rows = approval.value?.handledTrend || []
  return {
    color: [SCREEN_COLORS[1]],
    tooltip,
    grid: { left: 8, right: 20, top: 26, bottom: 24, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.label), boundaryGap: false, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: [{
      name: '办结量', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
      data: rows.map(i => i.value),
      lineStyle: { width: 2.4, shadowColor: scrA('mint', .7), shadowBlur: 14 },
      areaStyle: {
        color: {
          type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [{ offset: 0, color: scrA('mint', .38) }, { offset: 1, color: scrA('mint', 0) }]
        }
      }
    }]
  }
})

// ==================== 屏 3 图表 ====================

const hasAttendanceRecords = computed(() => (attendance.value?.summary?.records || 0) > 0)

const attendancePieOption = computed(() => {
  const s = attendance.value?.summary || {}
  const rows = [
    { name: '迟到', value: s.late || 0 },
    { name: '早退', value: s.early || 0 },
    { name: '旷工', value: s.absenteeism || 0 },
    { name: '正常', value: Math.max((s.records || 0) - (s.late || 0) - (s.early || 0) - (s.absenteeism || 0), 0) }
  ]
  return {
    ...ringOption(rows),
    color: [SCREEN_COLORS[2], SCREEN_COLORS[3], scrC('danger'), SCREEN_COLORS[1]]
  }
})

/** 个人版：我的考勤构成 */
const myAttendStatusOption = computed(() => ({
  ...ringOption(attendance.value?.statusDistribution || []),
  color: [SCREEN_COLORS[1], SCREEN_COLORS[2], SCREEN_COLORS[3], scrC('danger')]
}))

const deptAttendanceOption = computed(() => {
  const rows = [...(attendance.value?.deptAttendance || [])].reverse()
  return {
    tooltip: { ...tooltip, formatter: p => `${p[0].name}<br/>出勤率 ${p[0].value}%` },
    grid: { left: 8, right: 56, top: 16, bottom: 12, containLabel: true },
    xAxis: { type: 'value', max: 100, ...axisCommon },
    yAxis: { type: 'category', data: rows.map(i => i.deptName), ...axisCommon, splitLine: { show: false } },
    series: [{
      type: 'bar', barMaxWidth: 16, data: rows.map(i => i.normalRate),
      showBackground: true,
      backgroundStyle: { color: scrA('mint', .08), borderRadius: 6 },
      itemStyle: {
        borderRadius: [0, 6, 6, 0],
        shadowColor: scrA('mint', .4), shadowBlur: 10,
        color: { type: 'linear', x: 0, y: 0, x2: 1, y2: 0, colorStops: [{ offset: 0, color: scrA('mint', .35) }, { offset: 1, color: scrC('mint') }] }
      },
      label: { show: true, position: 'right', color: scrC('text-2'), fontSize: 12, formatter: '{c}%' }
    }]
  }
})

const monthlyOption = computed(() => {
  const rows = attendance.value?.trend || []
  return {
    color: [SCREEN_COLORS[1]],
    tooltip: { ...tooltip, formatter: p => `${p[0].name}<br/>出勤率 ${p[0].value}%` },
    grid: { left: 8, right: 20, top: 26, bottom: 24, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.label), boundaryGap: false, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', max: 100, ...axisCommon },
    series: [{
      name: '出勤率', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
      data: rows.map(i => i.normalRate),
      lineStyle: { width: 2.4, shadowColor: scrA('mint', .7), shadowBlur: 14 },
      areaStyle: {
        color: {
          type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [{ offset: 0, color: scrA('mint', .38) }, { offset: 1, color: scrA('mint', 0) }]
        }
      }
    }]
  }
})

/** 异常考勤趋势：迟到 / 早退 / 旷工，与出勤率趋势互为补充 */
const exceptTrendOption = computed(() => {
  const rows = attendance.value?.exceptTrend || []
  return {
    color: [SCREEN_COLORS[2], SCREEN_COLORS[4], scrC('danger')],
    tooltip,
    legend: { ...legend, bottom: 0 },
    grid: { left: 8, right: 16, top: 30, bottom: 30, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.label), boundaryGap: false, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: [
      {
        name: '迟到', type: 'line', smooth: true, symbol: 'circle', symbolSize: 5,
        data: rows.map(i => i.late),
        lineStyle: { width: 2, shadowColor: scrA('warn', .7), shadowBlur: 12 }
      },
      {
        name: '早退', type: 'line', smooth: true, symbol: 'circle', symbolSize: 5,
        data: rows.map(i => i.early),
        lineStyle: { width: 2, shadowColor: scrA('violet', .7), shadowBlur: 12 }
      },
      {
        name: '旷工', type: 'line', smooth: true, symbol: 'circle', symbolSize: 5,
        data: rows.map(i => i.absenteeism),
        lineStyle: { width: 2, shadowColor: scrA('danger', .7), shadowBlur: 12 }
      }
    ]
  }
})

/** 各部门加班时长排行 */
const deptOvertimeOption = computed(() => {
  const rows = [...(attendance.value?.deptOvertime || [])].reverse()
  return {
    tooltip: {
      ...tooltip,
      formatter: p => {
        const row = rows[p[0].dataIndex]
        return `${p[0].name}<br/>加班 ${p[0].value} 小时<br/>申请 ${row?.count ?? 0} 单`
      }
    },
    grid: { left: 8, right: 62, top: 16, bottom: 12, containLabel: true },
    xAxis: { type: 'value', ...axisCommon },
    yAxis: { type: 'category', data: rows.map(i => i.deptName), ...axisCommon, splitLine: { show: false } },
    series: [{
      type: 'bar', barMaxWidth: 16, data: rows.map(i => i.hours),
      showBackground: true,
      backgroundStyle: { color: scrA('primary', .08), borderRadius: 6 },
      itemStyle: {
        borderRadius: [0, 6, 6, 0],
        shadowColor: scrA('primary', .4), shadowBlur: 10,
        color: { type: 'linear', x: 0, y: 0, x2: 1, y2: 0, colorStops: [{ offset: 0, color: scrA('primary', .5) }, { offset: 1, color: scrC('primary') }] }
      },
      label: { show: true, position: 'right', color: scrC('text-2'), fontSize: 12, formatter: '{c} 小时' }
    }]
  }
})

// ==================== 屏 4 图表 ====================

const aiTrendOption = computed(() => {
  const rows = ai.value?.trend || []
  return {
    color: [SCREEN_COLORS[0]],
    tooltip,
    grid: { left: 8, right: 20, top: 26, bottom: 24, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.label), boundaryGap: false, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: [{
      name: '调用量', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
      data: rows.map(i => i.calls),
      lineStyle: { width: 2.4, shadowColor: scrA('primary', .85), shadowBlur: 14 },
      areaStyle: {
        color: {
          type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [{ offset: 0, color: scrA('primary', .42) }, { offset: 1, color: scrA('primary', 0) }]
        }
      }
    }]
  }
})

/** 能力占比用紧凑版环形图（这一屏里它只占一列宽） */
const aiCapabilityOption = computed(() => ({
  ...statusRingOption((ai.value?.capabilities || []).map(i => ({ name: i.capability, value: i.count }))),
  color: SCREEN_COLORS
}))

/** 能力表现：柱＝平均耗时，折线＝成功率，双轴对比「快不快」与「稳不稳」 */
const capabilityPerfOption = computed(() => {
  const rows = [...(ai.value?.capabilityPerf || [])].reverse()
  return {
    tooltip: {
      ...tooltip,
      formatter: p => {
        const row = rows[p[0].dataIndex]
        return `${row.capability}<br/>调用 ${row.calls} 次<br/>平均耗时 ${row.avgMs} ms<br/>成功率 ${row.successRate}%`
      }
    },
    legend: { ...legend, bottom: 0 },
    grid: { left: 8, right: 20, top: 26, bottom: 30, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.capability), ...axisCommon, splitLine: { show: false } },
    yAxis: [
      { type: 'value', name: 'ms', nameTextStyle: { color: scrC('text-3'), fontSize: 11 }, ...axisCommon },
      { type: 'value', name: '%', max: 100, nameTextStyle: { color: scrC('text-3'), fontSize: 11 }, ...axisCommon, splitLine: { show: false } }
    ],
    series: [
      {
        name: '平均耗时', type: 'bar', barMaxWidth: 18, data: rows.map(i => i.avgMs),
        showBackground: true,
        backgroundStyle: { color: scrA('primary', .08), borderRadius: 6 },
        itemStyle: {
          borderRadius: [6, 6, 0, 0],
          shadowColor: scrA('primary', .4), shadowBlur: 10,
          color: { type: 'linear', x: 0, y: 0, x2: 0, y2: 1, colorStops: [{ offset: 0, color: scrC('primary') }, { offset: 1, color: scrA('primary', .25) }] }
        }
      },
      {
        name: '成功率', type: 'line', yAxisIndex: 1, smooth: true, symbol: 'circle', symbolSize: 6,
        data: rows.map(i => i.successRate),
        lineStyle: { width: 2.2, color: scrC('mint'), shadowColor: scrA('mint', .7), shadowBlur: 12 },
        itemStyle: { color: scrC('mint') }
      }
    ]
  }
})

// ==================== 屏 5 · 系统治理图表 ====================

const governanceTrendOption = computed(() => {
  const rows = governance.value?.operationTrend || []
  return {
    color: [SCREEN_COLORS[4]],
    tooltip,
    grid: { left: 8, right: 20, top: 26, bottom: 24, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.label), boundaryGap: false, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: [{
      name: '操作量', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
      data: rows.map(i => i.count),
      lineStyle: { width: 2.4, shadowColor: scrA('violet', .8), shadowBlur: 14 },
      areaStyle: {
        color: {
          type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [{ offset: 0, color: scrA('violet', .38) }, { offset: 1, color: scrA('violet', 0) }]
        }
      }
    }]
  }
})

const governanceAccountOption = computed(() => ({
  ...ringOption(governance.value?.accountStatus || []),
  color: [SCREEN_COLORS[1], SCREEN_COLORS[3]]
}))

const governanceRoleOption = computed(() => rankBarOption(
  governance.value?.roleDistribution || [], 'name', 'value', [scrC('deep'), scrC('primary')], ' 人'
))

const governanceDeptOption = computed(() => rankBarOption(
  governance.value?.deptHeadcount || [], 'name', 'value', [scrA('mint', .35), scrC('mint')], ' 人'
))

/** 登录活跃趋势：按最后一次登录时间分桶，看平台活跃随时间维度的变化 */
const governanceLoginOption = computed(() => {
  const rows = governance.value?.loginTrend || []
  return {
    color: [SCREEN_COLORS[1]],
    tooltip,
    grid: { left: 8, right: 16, top: 20, bottom: 22, containLabel: true },
    xAxis: { type: 'category', data: rows.map(i => i.label), boundaryGap: false, ...axisCommon, splitLine: { show: false } },
    yAxis: { type: 'value', minInterval: 1, ...axisCommon },
    series: [{
      name: '活跃用户', type: 'line', smooth: true, symbol: 'circle', symbolSize: 5,
      data: rows.map(i => i.count),
      lineStyle: { width: 2.2, shadowColor: scrA('mint', .7), shadowBlur: 12 },
      areaStyle: {
        color: {
          type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [{ offset: 0, color: scrA('mint', .34) }, { offset: 1, color: scrA('mint', 0) }]
        }
      }
    }]
  }
})

// ==================== 辅助 ====================

const feedRows = computed(() => (stream.value.length > 6 ? [...stream.value, ...stream.value] : stream.value))
const feedScrollDuration = computed(() => `${Math.max(stream.value.length * 1.6, 18)}s`)

const pendingRows = computed(() => {
  const list = approval.value?.pendingTasks || []
  return list.length > 4 ? [...list, ...list] : list
})
const pendingScrollDuration = computed(() => `${Math.max((approval.value?.pendingTasks?.length || 0) * 2.4, 16)}s`)

const recordRows = computed(() => {
  const list = attendance.value?.recentRecords || []
  return list.length > 4 ? [...list, ...list] : list
})
const recordScrollDuration = computed(() => `${Math.max((attendance.value?.recentRecords?.length || 0) * 2.4, 16)}s`)

/** 个人版「我最近的流程」：整行横向滚动 */
const recentRows = computed(() => {
  const list = overview.value?.recentProcesses || []
  return list.length > 4 ? [...list, ...list] : list
})
const recentScrollDuration = computed(() => `${Math.max((overview.value?.recentProcesses?.length || 0) * 2.2, 18)}s`)

function moduleWidth(item) {
  const rows = governance.value?.moduleDistribution || []
  const max = Math.max(...rows.map(i => i.value), 1)
  return Math.round((item.value / max) * 100)
}

const STATUS_COLORS = { 审批中: scrC('warn'), 已通过: scrC('mint'), 已驳回: scrC('danger'), 已撤销: scrC('text-3') }

function statusColor(item) {
  return STATUS_COLORS[item.statusName] || scrC('text-2')
}

const ATTEND_COLORS = { 正常: scrC('mint'), 迟到: scrC('warn'), 早退: scrC('warn'), 旷工: scrC('danger'), 请假: scrC('text-3') }

function attendStatusColor(item) {
  return ATTEND_COLORS[item.statusName] || scrC('text-2')
}
</script>

<style scoped lang="scss">
.screen-root {
  position: fixed; inset: 0; overflow: hidden; background: rgb(var(--scr-bg-0-rgb)); color: rgb(var(--scr-text-rgb));
  font-family: 'Microsoft YaHei', 'PingFang SC', system-ui, sans-serif;
}

/* ---------- 背景：深空蓝 + 极光 + 缓动网格 ---------- */
.screen-bg {
  position: absolute; inset: 0; overflow: hidden;
  background:
    radial-gradient(1200px 680px at 50% -10%, var(--scr-halo-a), transparent 62%),
    radial-gradient(900px 520px at 10% 96%, var(--scr-halo-b), transparent 62%),
    radial-gradient(880px 500px at 92% 88%, var(--scr-halo-c), transparent 60%),
    linear-gradient(180deg, rgb(var(--scr-bg-0-rgb)) 0%, rgb(var(--scr-bg-1-rgb)) 48%, rgb(var(--scr-bg-2-rgb)) 100%);
}
.screen-bg::before {
  content: ''; position: absolute; inset: -80px; opacity: .5;
  background-image:
    linear-gradient(rgb(var(--scr-primary-rgb) / .07) 1px, transparent 1px),
    linear-gradient(90deg, rgb(var(--scr-primary-rgb) / .07) 1px, transparent 1px);
  background-size: 60px 60px;
  animation: gridDrift 26s linear infinite;
}
.screen-bg::after {
  content: ''; position: absolute; left: 50%; top: -30%; width: 70%; height: 90%;
  transform: translateX(-50%);
  background: radial-gradient(closest-side, rgb(var(--scr-primary-rgb) / .16), transparent);
  animation: aurora 9s ease-in-out infinite;
}
@keyframes gridDrift { to { transform: translate(60px, 60px); } }
@keyframes aurora {
  0%, 100% { opacity: .5; transform: translateX(-50%) scale(1); }
  50% { opacity: .95; transform: translateX(-50%) scale(1.12); }
}

/* ---------- 滚动容器 ----------
   大屏不再强制压成一屏：内容比视口高时向下滚动，
   高度由 canvasStyle 按「舞台真实高度 × 缩放比」撑出，舞台本身仍是绝对定位。 */
.screen-scroll {
  position: absolute; inset: 0; overflow-y: auto; overflow-x: hidden;
  /* 底部给固定导航让出位置，否则长屏最后一行会被导航压住 */
  padding-bottom: 84px; box-sizing: border-box;
  scrollbar-width: thin;
  scrollbar-color: rgb(var(--scr-primary-rgb) / .55) transparent;
}
.screen-scroll::-webkit-scrollbar { width: 8px; }
.screen-scroll::-webkit-scrollbar-track { background: transparent; }
.screen-scroll::-webkit-scrollbar-thumb {
  border-radius: 4px;
  background: linear-gradient(180deg, rgb(var(--scr-primary-rgb) / .7), rgb(var(--scr-accent-rgb) / .4));
}
.screen-canvas { position: relative; width: 100%; }

.screen-stage {
  position: absolute; left: 50%; top: 0; display: flex; flex-direction: column;
  padding: 0 22px 10px; transform-origin: top center; box-sizing: border-box;
}

/* ---------- 顶部标题栏 ---------- */
.screen-header {
  flex: 0 0 auto; height: 82px; display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; gap: 18px;
}
.header-side { display: flex; align-items: center; gap: 10px; font-size: 13px; color: rgb(var(--scr-text-2-rgb)); }
.header-left { justify-content: flex-start; }
.header-right { justify-content: flex-end; }

/* 时间维度筛选：直角小圆角，不用胶囊 */
.range-picker { display: flex; gap: 4px; padding: 2px; border-radius: 6px; background: rgb(var(--scr-panel-rgb) / .55); }
.range-item {
  height: 26px; padding: 0 11px; border: 1px solid transparent; border-radius: 4px; cursor: pointer;
  background: transparent; color: rgb(var(--scr-text-3-rgb));
  font-size: 13px; letter-spacing: .5px; white-space: nowrap; transition: all .22s;
}
.range-item:hover { color: rgb(var(--scr-text-rgb)); background: rgb(var(--scr-deep-rgb) / .18); }
.range-item.active {
  color: #ffffff; border-color: rgb(var(--scr-accent-rgb) / .5);
  background: linear-gradient(180deg, rgb(var(--scr-primary-rgb) / .55), rgb(var(--scr-deep-rgb) / .16));
  box-shadow: 0 0 14px rgb(var(--scr-primary-rgb) / .45), inset 0 0 10px rgb(var(--scr-primary-rgb) / .28);
}
.side-text { letter-spacing: .4px; }
.side-text.dim { color: rgb(var(--scr-text-3-rgb)); }
.side-sep { width: 1px; height: 14px; background: linear-gradient(180deg, transparent, rgb(var(--scr-accent-rgb) / .6), transparent); }
.live-dot {
  width: 8px; height: 8px; border-radius: 50%; background: rgb(var(--scr-mint-rgb));
  box-shadow: 0 0 10px rgb(var(--scr-mint-rgb) / .95); animation: livePulse 1.8s ease-in-out infinite;
}
@keyframes livePulse {
  0%, 100% { opacity: 1; transform: scale(1); }
  50% { opacity: .35; transform: scale(.72); }
}

.header-center { display: flex; align-items: center; gap: 16px; }
.hdr-title-wrap { position: relative; padding: 0 34px 6px; }
.hdr-title-wrap::before {
  content: ''; position: absolute; left: 0; right: 0; bottom: 0; height: 2px;
  background: linear-gradient(90deg, transparent, rgb(var(--scr-accent-rgb) / .95), transparent);
  box-shadow: 0 0 14px rgb(var(--scr-primary-rgb) / .8);
}
.hdr-title-wrap::after {
  content: ''; position: absolute; left: 50%; bottom: -14px; width: 220px; height: 26px;
  transform: translateX(-50%);
  background: radial-gradient(closest-side, rgb(var(--scr-primary-rgb) / .38), transparent);
}
.hdr-title {
  margin: 0; font-size: 33px; font-weight: 800; line-height: 1.12; letter-spacing: 6px; white-space: nowrap;
  background: linear-gradient(100deg, rgb(var(--scr-primary-rgb)) 18%, rgb(var(--scr-accent-rgb)) 42%, rgb(var(--scr-accent-rgb)) 56%, rgb(var(--scr-primary-rgb)) 82%);
  background-size: 240% 100%;
  -webkit-background-clip: text; background-clip: text; color: transparent;
  animation: titleFlow 6s linear infinite;
  text-shadow: 0 0 22px rgb(var(--scr-primary-rgb) / .35);
}
@keyframes titleFlow {
  0% { background-position: 130% 0; }
  100% { background-position: -130% 0; }
}
.hdr-en {
  margin: 5px 0 0; text-align: center; font-size: 10px; letter-spacing: 3.4px; color: rgb(var(--scr-text-3-rgb));
}

.hdr-wing { width: 168px; height: 1px; background: linear-gradient(90deg, transparent, rgb(var(--scr-accent-rgb) / .7)); position: relative; }
.hdr-wing::before {
  content: ''; position: absolute; top: -3px; width: 62px; height: 7px;
  border-top: 2px solid rgb(var(--scr-accent-rgb) / .9); border-radius: 2px;
}
.hdr-wing::after {
  content: ''; position: absolute; top: -2px; width: 6px; height: 6px; border-radius: 50%;
  background: rgb(var(--scr-accent-rgb)); box-shadow: 0 0 12px rgb(var(--scr-accent-rgb) / 1);
  animation: dotRun 4s linear infinite;
}
.wing-left { background: linear-gradient(270deg, transparent, rgb(var(--scr-accent-rgb) / .7)); }
.wing-left::before { right: 0; transform: skewX(-38deg); }
.wing-left::after { right: 0; }
.wing-right::before { left: 0; transform: skewX(38deg); }
.wing-right::after { left: 0; animation-direction: reverse; }
@keyframes dotRun {
  0% { opacity: 0; transform: translateX(0); }
  40% { opacity: 1; }
  100% { opacity: 0; transform: translateX(-150px); }
}

.clock {
  font-size: 22px; font-weight: 700; color: rgb(var(--scr-primary-rgb)); font-variant-numeric: tabular-nums;
  text-shadow: 0 0 16px rgb(var(--scr-primary-rgb) / .8);
}
.user-chip {
  display: flex; align-items: center; gap: 6px; padding: 4px 12px; border-radius: 14px;
  font-size: 13px; color: rgb(var(--scr-text-rgb)); border: 1px solid rgb(var(--scr-accent-rgb) / .35);
  background: rgb(var(--scr-panel-rgb) / .6);
}
.user-chip em { font-style: normal; font-size: 11px; color: rgb(var(--scr-text-3-rgb)); }
.ghost-btn { background: rgb(var(--scr-panel-rgb) / .75); border: 1px solid rgb(var(--scr-accent-rgb) / .38); color: rgb(var(--scr-text-rgb)); }
.ghost-btn:hover { border-color: rgb(var(--scr-accent-rgb) / .85); color: #fff; background: rgb(var(--scr-panel-rgb) / .85); box-shadow: 0 0 14px rgb(var(--scr-primary-rgb) / .5); }

.header-line { position: relative; flex: 0 0 auto; height: 2px; margin: 2px 0 12px; overflow: hidden;
  background: linear-gradient(90deg, transparent, rgb(var(--scr-primary-rgb) / .45) 18%, rgb(var(--scr-accent-rgb) / .75) 50%, rgb(var(--scr-primary-rgb) / .45) 82%, transparent); }
.header-line i {
  position: absolute; top: 0; left: -12%; width: 12%; height: 100%;
  background: linear-gradient(90deg, transparent, rgb(var(--scr-accent-rgb)), transparent);
  box-shadow: 0 0 12px rgb(var(--scr-accent-rgb) / 1);
  animation: lineRun 5s linear infinite;
}
@keyframes lineRun { 0% { left: -14%; } 100% { left: 104%; } }

/* ---------- 主体 ---------- */
.screen-body { position: relative; flex: 0 0 auto; }
.panel-grid {
  /* 888 = 一屏 1080 减去头部、分割线与底部固定导航，普通屏保持不用滚动 */
  position: relative; display: grid; gap: 14px; height: 888px;
  grid-template-columns: repeat(3, minmax(0, 1fr)); grid-template-rows: 96px minmax(0, 1fr) minmax(0, 1fr);
}
/* 运营总览屏共三行内容区（KPI 一行 + 三行面板），显式定义行高避免溢出 imaginary-row */
.panel-grid.rows-4 { grid-template-rows: 96px repeat(3, minmax(0, 1fr)); }
/* 运营总览是长屏：KPI 一行 + 400 的全国分布行，之后每行统一 340，
   高度放开交给滚动容器。所有面板走同一套三列网格，靠 span 拼行，
   不会再有「独家占一整行又很扁」的面板。 */
.panel-grid.overview-long {
  height: auto;
  grid-template-rows: 96px 400px;
  grid-auto-rows: 340px;
}

/* 地图面板：左边地图 + 右边地区排行。
   又宽又矮的容器里地图只能按高度适配，光一张图会空掉两侧，
   所以把右栏填成排行，地图区收窄后也更贴近地图本身的长宽比。 */
.map-panel { position: relative; }
.map-deck { flex: 1 1 auto; min-height: 0; display: flex; gap: 16px; }
.map-stage-wrap { position: relative; flex: 1 1 auto; min-width: 0; }
.map-deck > .map-stage-wrap > .chart-box { min-width: 0; height: 100%; }
/* 地图下方的发光圆台：纯 CSS 装饰，不接收事件，不遮挡地图交互 */
.map-halo {
  position: absolute; left: 50%; bottom: -6%; width: 62%; height: 30%;
  transform: translateX(-50%); pointer-events: none; z-index: 0;
  border-radius: 50%;
  background: radial-gradient(ellipse at center,
    rgb(var(--scr-primary-rgb) / .22) 0%,
    rgb(var(--scr-accent-rgb) / .12) 32%,
    transparent 68%);
  box-shadow:
    0 -10px 40px rgb(var(--scr-primary-rgb) / .18),
    inset 0 0 30px rgb(var(--scr-primary-rgb) / .12);
  animation: halo-breathe 4s ease-in-out infinite;
}
@keyframes halo-breathe {
  0%, 100% { opacity: .7; transform: translateX(-50%) scale(1); }
  50% { opacity: 1; transform: translateX(-50%) scale(1.04); }
}
.region-rank {
  flex: 0 0 300px; margin: 0; padding: 0 0 0 16px; list-style: none; overflow: hidden;
  border-left: 1px solid rgb(var(--scr-primary-rgb) / .18);
  display: flex; flex-direction: column; justify-content: center; gap: 7px;
}
.region-rank li {
  display: grid; grid-template-columns: 18px minmax(0, 1fr) auto; align-items: center;
  gap: 2px 8px; font-size: 12px;
}
.rr-rank {
  grid-row: span 2; width: 18px; height: 18px; display: grid; place-items: center; border-radius: 4px;
  font-size: 11px; font-weight: 700; color: rgb(var(--scr-bg-0-rgb));
  background: linear-gradient(135deg, rgb(var(--scr-accent-rgb)), rgb(var(--scr-primary-rgb)));
  box-shadow: 0 0 10px rgb(var(--scr-primary-rgb) / .5);
}
/* 前三名给亮底，后面的退成底板色，避免整列都在发光 */
.region-rank li:nth-child(n+4) .rr-rank {
  background: rgb(var(--scr-panel-rgb) / .5); color: rgb(var(--scr-text-3-rgb)); box-shadow: none;
}
/* 个人版把自己所在的地区单独标出来 */
.region-rank li.self .rr-rank {
  background: rgb(var(--scr-warn-rgb)); color: rgb(var(--scr-bg-0-rgb));
  box-shadow: 0 0 10px rgb(var(--scr-warn-rgb) / .6);
}
.region-rank li.self .rr-name { color: rgb(var(--scr-warn-rgb)); }
.rr-name { color: rgb(var(--scr-text-2-rgb)); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rr-value { color: rgb(var(--scr-text-rgb)); font-weight: 700; font-variant-numeric: tabular-nums; }
.rr-track {
  grid-column: 2 / -1; height: 4px; border-radius: 2px; overflow: hidden;
  background: rgb(var(--scr-primary-rgb) / .1);
}
.rr-track i {
  display: block; height: 100%; border-radius: 2px; transform-origin: left center;
  background: linear-gradient(90deg, rgb(var(--scr-primary-rgb) / .45), rgb(var(--scr-accent-rgb)));
  animation: deckGrow .9s cubic-bezier(.22, .9, .3, 1) both;
}
.kpi-row { grid-column: 1 / -1; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; }
.kpi-row.five { grid-template-columns: repeat(5, minmax(0, 1fr)); }

/* ---------- 径向流程状态构成 ----------
   图表和极坐标同心：中心 46% 高度、外径取极坐标 radius 的 74%，
   扫描光带靠 CSS 转，不动 ECharts，省掉一路 dispatchAction 轮播。 */
.radial-wrap { position: relative; flex: 1 1 auto; min-height: 0; display: flex; }
.radial-scan {
  position: absolute; left: 50%; top: 46%; height: 57%; aspect-ratio: 1 / 1;
  /* translate 与 transform 相互独立，旋转动画不会把光带带偏 */
  translate: -50% -50%;
  border-radius: 50%; pointer-events: none;
  /* 一条带渐亮拖尾的光弧，转起来像雷达扫描 */
  background: conic-gradient(
    from 0deg,
    transparent 0deg 252deg,
    rgb(var(--scr-accent-rgb) / .06) 264deg,
    rgb(var(--scr-accent-rgb) / .2) 312deg,
    rgb(var(--scr-accent-rgb) / .46) 352deg,
    transparent 360deg
  );
  -webkit-mask-image: radial-gradient(closest-side, transparent 30%, #000 36%, #000 100%);
  mask-image: radial-gradient(closest-side, transparent 30%, #000 36%, #000 100%);
  animation: radialSpin 6s linear infinite;
}
@keyframes radialSpin {
  to { transform: rotate(360deg); }
}

/* ---------- 面板（DataV 风格四角 + 流光） ---------- */
.panel {
  position: relative; min-width: 0; min-height: 0; display: flex; flex-direction: column; gap: 8px; padding: 12px 16px 10px;
  border: 1px solid rgb(var(--scr-primary-rgb) / .18); border-radius: 8px;
  background:
    linear-gradient(180deg, rgb(var(--scr-deep-rgb) / .42), rgb(var(--scr-panel-rgb) / .08) 42%),
    linear-gradient(160deg, rgb(var(--scr-panel-rgb) / .92), rgb(var(--scr-panel-rgb) / .88));
  box-shadow: inset 0 0 30px rgb(var(--scr-deep-rgb) / .16), 0 0 18px rgb(var(--scr-panel-rgb) / .6);
  animation: panelIn .55s ease both;
}
@keyframes panelIn {
  from { opacity: 0; transform: translateY(14px); }
  to { opacity: 1; transform: translateY(0); }
}
/* 面板逐个错峰入场：整屏同时弹出会显得生硬 */
@for $i from 1 through 8 {
  .panel-grid > :nth-child(#{$i}) { animation-delay: #{0.05 * $i}s; }
}
.panel-corner {
  position: absolute; inset: 0; border-radius: inherit; pointer-events: none;
  background-image:
    linear-gradient(rgb(var(--scr-accent-rgb)), rgb(var(--scr-accent-rgb))), linear-gradient(rgb(var(--scr-accent-rgb)), rgb(var(--scr-accent-rgb))),
    linear-gradient(rgb(var(--scr-accent-rgb)), rgb(var(--scr-accent-rgb))), linear-gradient(rgb(var(--scr-accent-rgb)), rgb(var(--scr-accent-rgb))),
    linear-gradient(rgb(var(--scr-accent-rgb)), rgb(var(--scr-accent-rgb))), linear-gradient(rgb(var(--scr-accent-rgb)), rgb(var(--scr-accent-rgb))),
    linear-gradient(rgb(var(--scr-accent-rgb)), rgb(var(--scr-accent-rgb))), linear-gradient(rgb(var(--scr-accent-rgb)), rgb(var(--scr-accent-rgb)));
  background-size: 16px 2px, 2px 16px, 16px 2px, 2px 16px, 16px 2px, 2px 16px, 16px 2px, 2px 16px;
  background-position: left top, left top, right top, right top, left bottom, left bottom, right bottom, right bottom;
  background-repeat: no-repeat;
  filter: drop-shadow(0 0 6px rgb(var(--scr-accent-rgb) / .65));
  animation: cornerBreath 3.4s ease-in-out infinite;
}
@keyframes cornerBreath { 0%, 100% { opacity: .55; } 50% { opacity: 1; } }
.panel::after {
  content: ''; position: absolute; top: 0; left: 6%; width: 34%; height: 1px; pointer-events: none;
  background: linear-gradient(90deg, transparent, rgb(var(--scr-accent-rgb) / .95), transparent);
  animation: panelScan 5.5s linear infinite;
}
@keyframes panelScan {
  0% { transform: translateX(-60%); opacity: 0; }
  25% { opacity: 1; }
  100% { transform: translateX(280%); opacity: 0; }
}
.span-2 { grid-column: span 2; }
.span-3 { grid-column: 1 / -1; }

/* ---------- 运营中枢：中间主视觉 + 左右两条数据带 ----------
   这个面板是两列宽（约 1246px），只放一个圆环会空掉大半，
   两侧各挂一条数据带：左边是后端下发的 KPI，右边是流程类型分布 Top。 */
.core-panel { overflow: hidden; }
.core-deck { flex: 1 1 auto; min-height: 0; display: flex; align-items: center; gap: 20px; }
/* ScreenCore 自身是 flex:1 + width:100%，这里把它固定成中间那一段 */
.core-deck > .screen-core { flex: 0 0 auto; width: auto; }
.deck-col {
  flex: 1 1 0; min-width: 0; height: 100%;
  display: flex; flex-direction: column; justify-content: center; gap: 8px;
}
.deck-cap {
  margin: 0; display: flex; align-items: center; gap: 7px;
  font-size: 12px; letter-spacing: 1px; color: rgb(var(--scr-text-3-rgb));
}
.deck-cap::before {
  content: ''; width: 3px; height: 11px; border-radius: 2px;
  background: linear-gradient(180deg, rgb(var(--scr-accent-rgb)), rgb(var(--scr-primary-rgb)));
  box-shadow: 0 0 8px rgb(var(--scr-primary-rgb) / .8);
}
.deck-cap em { font-style: normal; font-size: 10px; letter-spacing: 1.4px; text-transform: uppercase; opacity: .75; }

/* 左栏：KPI 刻度条 */
.deck-vitals {
  flex: 1 1 auto; min-height: 0; margin: 0; padding: 0; list-style: none;
  display: flex; flex-direction: column; justify-content: center; gap: 8px;
}
.deck-vitals li {
  display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: baseline; gap: 4px 8px;
  padding: 5px 9px 7px; border-radius: 5px;
  border-left: 2px solid rgb(var(--scr-primary-rgb) / .55);
  background: linear-gradient(90deg, rgb(var(--scr-deep-rgb) / .34), rgb(var(--scr-panel-rgb) / .06));
}
.dv-name { font-size: 12px; color: rgb(var(--scr-text-3-rgb)); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dv-value { font-size: 18px; font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; }
.dv-value em { margin-left: 3px; font-size: 11px; font-style: normal; font-weight: 500; opacity: .8; }
.dv-track {
  grid-column: 1 / -1; height: 3px; border-radius: 2px; overflow: hidden;
  background: rgb(var(--scr-primary-rgb) / .12);
}
.dv-track i {
  display: block; width: 100%; height: 100%;
  background: linear-gradient(90deg, rgb(var(--scr-primary-rgb) / .25), rgb(var(--scr-accent-rgb)));
  animation: deckPulse 3.2s ease-in-out infinite;
}
@keyframes deckPulse {
  0%, 100% { opacity: .4; }
  50% { opacity: 1; }
}
/* KPI 的告警色沿用卡片那套 tone 名 */
.deck-vitals li.green { border-left-color: rgb(var(--scr-mint-rgb) / .8); }
.deck-vitals li.green .dv-value { color: rgb(var(--scr-mint-rgb)); }
.deck-vitals li.cyan { border-left-color: rgb(var(--scr-accent-rgb) / .8); }
.deck-vitals li.cyan .dv-value { color: rgb(var(--scr-accent-rgb)); }
.deck-vitals li.amber { border-left-color: rgb(var(--scr-warn-rgb) / .85); }
.deck-vitals li.amber .dv-value { color: rgb(var(--scr-warn-rgb)); }
.deck-vitals li.red { border-left-color: rgb(var(--scr-danger-rgb) / .85); }
.deck-vitals li.red .dv-value { color: rgb(var(--scr-danger-rgb)); }

/* 右栏：流程类型分布排行 */
.deck-types {
  flex: 1 1 auto; min-height: 0; margin: 0; padding: 0; list-style: none;
  display: flex; flex-direction: column; justify-content: center; gap: 6px;
}
.deck-types li {
  display: grid; grid-template-columns: 20px minmax(0, 1fr) auto; align-items: center;
  gap: 2px 8px; font-size: 12px;
}
.dt-rank {
  grid-row: span 2; width: 20px; height: 20px; display: grid; place-items: center; border-radius: 4px;
  font-size: 11px; font-weight: 700; color: rgb(var(--scr-bg-0-rgb));
  background: linear-gradient(135deg, rgb(var(--scr-accent-rgb)), rgb(var(--scr-primary-rgb)));
  box-shadow: 0 0 10px rgb(var(--scr-primary-rgb) / .55);
}
/* 前三名给亮底，后面的退成底板色，避免整列都在发光 */
.deck-types li:nth-child(n+4) .dt-rank {
  background: rgb(var(--scr-panel-rgb) / .5); color: rgb(var(--scr-text-3-rgb)); box-shadow: none;
}
.dt-name { color: rgb(var(--scr-text-2-rgb)); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dt-value { color: rgb(var(--scr-text-rgb)); font-weight: 700; font-variant-numeric: tabular-nums; }
.dt-track {
  grid-column: 2 / -1; height: 4px; border-radius: 2px; overflow: hidden;
  background: rgb(var(--scr-primary-rgb) / .1);
}
.dt-track i {
  display: block; height: 100%; border-radius: 2px; transform-origin: left center;
  background: linear-gradient(90deg, rgb(var(--scr-primary-rgb) / .45), rgb(var(--scr-accent-rgb)));
  animation: deckGrow .9s cubic-bezier(.22, .9, .3, 1) both;
}
@keyframes deckGrow {
  from { transform: scaleX(0); }
  to { transform: scaleX(1); }
}

/* ---------- KPI 卡（图标 + 滚动数字 + 扫光） ---------- */
.kpi-card {
  position: relative; overflow: hidden; display: flex; align-items: center; gap: 14px; padding: 10px 16px;
  border-radius: 8px; border: 1px solid rgb(var(--scr-primary-rgb) / .2);
  background: linear-gradient(120deg, rgb(var(--scr-panel-rgb) / .92), rgb(var(--scr-panel-rgb) / .78));
  box-shadow: inset 0 0 22px rgb(var(--scr-deep-rgb) / .22);
  animation: panelIn .5s ease both;
  --tone: rgb(var(--scr-primary-rgb));
}
.kpi-card.green { --tone: rgb(var(--scr-mint-rgb)); }
.kpi-card.amber { --tone: rgb(var(--scr-warn-rgb)); }
.kpi-card.red { --tone: rgb(var(--scr-danger-rgb)); }
.kpi-card.cyan { --tone: rgb(var(--scr-accent-rgb)); }
.kpi-card.purple { --tone: rgb(var(--scr-violet-rgb)); }
.kpi-card.gray { --tone: rgb(var(--scr-text-3-rgb)); }
.kpi-card::before {
  content: ''; position: absolute; left: 0; top: 16%; bottom: 16%; width: 3px; border-radius: 0 3px 3px 0;
  background: linear-gradient(180deg, var(--tone), transparent);
  box-shadow: 0 0 12px var(--tone);
}
.kpi-sweep {
  position: absolute; top: 0; left: -50%; width: 42%; height: 100%; pointer-events: none;
  transform: skewX(-18deg);
  background: linear-gradient(90deg, transparent, rgb(var(--scr-accent-rgb) / .16), transparent);
  animation: kpiSweep 5.5s ease-in-out infinite;
}
@keyframes kpiSweep {
  0% { left: -50%; }
  55% { left: 118%; }
  100% { left: 118%; }
}
.kpi-icon {
  flex: 0 0 auto; width: 46px; height: 46px; display: grid; place-items: center; border-radius: 50%;
  font-size: 22px; color: var(--tone);
  border: 1px solid rgb(var(--scr-accent-rgb) / .35);
  background: radial-gradient(circle at 50% 35%, rgb(var(--scr-primary-rgb) / .28), rgb(var(--scr-panel-rgb) / .7));
  box-shadow: 0 0 16px rgb(var(--scr-primary-rgb) / .35), inset 0 0 12px rgb(var(--scr-primary-rgb) / .22);
}
.kpi-text { min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.kpi-label { margin: 0; font-size: 13px; color: rgb(var(--scr-text-3-rgb)); letter-spacing: .5px; }
.kpi-value {
  margin: 0; font-size: 27px; font-weight: 700; line-height: 1.15; color: rgb(var(--scr-text-rgb));
  font-variant-numeric: tabular-nums; text-shadow: 0 0 18px rgb(var(--scr-primary-rgb) / .55);
}
.kpi-unit { margin-left: 5px; font-size: 13px; font-weight: 500; color: rgb(var(--scr-text-3-rgb)); }

/* ---------- 滚动列表（无缝） ---------- */
.feed-panel { overflow: hidden; }
.feed-viewport {
  position: relative; flex: 1 1 auto; min-height: 0; overflow: hidden;
  -webkit-mask-image: linear-gradient(180deg, transparent, #000 8%, #000 92%, transparent);
  mask-image: linear-gradient(180deg, transparent, #000 8%, #000 92%, transparent);
}
.feed-track { display: flex; flex-direction: column; gap: 6px; }
.feed-track.is-scroll { animation-name: feedScroll; animation-timing-function: linear; animation-iteration-count: infinite; }
.feed-track.is-scroll:hover { animation-play-state: paused; }
@keyframes feedScroll {
  from { transform: translateY(0); }
  to { transform: translateY(-50%); }
}
.feed-item {
  display: grid; grid-template-columns: 88px 58px minmax(0, 1fr) 62px; align-items: center; gap: 8px;
  padding: 7px 10px; border-radius: 5px; font-size: 13px;
  background: linear-gradient(90deg, rgb(var(--scr-deep-rgb) / .55), rgb(var(--scr-panel-rgb) / .18));
  border-left: 2px solid rgb(var(--scr-primary-rgb) / .45);
  transition: background .2s;
}
.feed-item:hover { background: linear-gradient(90deg, rgb(var(--scr-deep-rgb) / .7), rgb(var(--scr-panel-rgb) / .25)); }
.task-item { grid-template-columns: 78px 78px minmax(0, 1fr) 70px; }
.record-item { grid-template-columns: minmax(0, 1fr) 78px; }

/* 整行的横向滚动列表（占满三列时用横向跑马灯，纵向列表会太稀） */
.feed-viewport-row {
  -webkit-mask-image: linear-gradient(90deg, transparent, #000 3%, #000 97%, transparent);
  mask-image: linear-gradient(90deg, transparent, #000 3%, #000 97%, transparent);
}
.feed-track-row {
  flex-direction: row; align-items: stretch; gap: 12px; width: max-content; height: 100%; padding: 2px 0;
}
.feed-track-row.is-scroll-row {
  animation-name: feedScrollRow; animation-timing-function: linear; animation-iteration-count: infinite;
}
.feed-track-row:hover { animation-play-state: paused; }
@keyframes feedScrollRow { from { transform: translateX(0); } to { transform: translateX(-50%); } }
.recent-item {
  flex: 0 0 auto; grid-template-columns: 124px minmax(0, 1fr) 76px; min-width: 320px; gap: 10px;
}
.feed-time { color: rgb(var(--scr-text-3-rgb)); font-variant-numeric: tabular-nums; }
.feed-name { color: rgb(var(--scr-text-rgb)); font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.feed-type { color: rgb(var(--scr-text-3-rgb)); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.feed-status { text-align: right; font-weight: 600; text-shadow: 0 0 10px currentColor; }
.feed-empty { margin: auto; padding-top: 40px; text-align: center; color: rgb(var(--scr-text-3-rgb)); font-size: 13px; }

/* ---------- 排行列表 ---------- */
.mode-list { flex: 1; min-height: 0; display: flex; flex-direction: column; justify-content: center; gap: 14px; padding: 0 4px; overflow: hidden; }
/* 一行里塞满 8 条的名次列表：收紧间距，避免把面板撑高溢出 */
.mode-list.tight { gap: 8px; justify-content: space-evenly; }
.mode-list.tight .mode-item { font-size: 12px; }
.mode-list.tight .mode-rank { width: 20px; height: 20px; font-size: 11px; }
.mode-item { display: grid; grid-template-columns: 26px 96px minmax(0, 1fr) 56px; align-items: center; gap: 12px; font-size: 13px; }
.mode-rank {
  width: 22px; height: 22px; display: grid; place-items: center; border-radius: 4px;
  font-size: 12px; font-weight: 700; color: rgb(var(--scr-bg-0-rgb));
  background: linear-gradient(135deg, rgb(var(--scr-accent-rgb)), rgb(var(--scr-primary-rgb)));
  box-shadow: 0 0 12px rgb(var(--scr-primary-rgb) / .6);
}
.mode-name { color: rgb(var(--scr-text-3-rgb)); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mode-bar { height: 8px; border-radius: 4px; overflow: hidden; background: rgb(var(--scr-panel-rgb) / .85); }
.mode-bar i {
  display: block; height: 100%; border-radius: 4px;
  background: linear-gradient(90deg, rgb(var(--scr-deep-rgb)), rgb(var(--scr-accent-rgb)));
  box-shadow: 0 0 12px rgb(var(--scr-primary-rgb) / .8);
  transition: width 1.2s cubic-bezier(.22, .9, .3, 1);
  animation: barGrow 1.2s cubic-bezier(.22, .9, .3, 1) both;
}
@keyframes barGrow { from { transform: scaleX(0); transform-origin: left center; } to { transform: scaleX(1); } }
.mode-value { text-align: right; color: rgb(var(--scr-text-rgb)); font-weight: 700; font-variant-numeric: tabular-nums; }

/* 无条形的纯名单列表：账号名 + 右对齐文案 */
.mode-list.plain .mode-item { grid-template-columns: 24px minmax(0, 1fr) 106px; gap: 10px; }
.mode-list.plain .mode-rank { width: 20px; height: 20px; font-size: 11px; }
.mode-list.plain .mode-value { font-size: 12px; color: rgb(var(--scr-text-2-rgb)); font-weight: 600; }

/* 窄列里的排行：数值与条形换行到第二行，避免横向挤成一团 */
.mode-list.compact { gap: 16px; }
.mode-list.compact .mode-item {
  grid-template-columns: 24px minmax(0, 1fr) 52px;
  grid-template-rows: auto auto;
  align-items: center;
  gap: 6px 8px;
}
.mode-list.compact .mode-rank { width: 20px; height: 20px; font-size: 11px; }
.mode-list.compact .mode-value { font-size: 12px; }
.mode-list.compact .mode-bar { grid-column: 1 / -1; height: 6px; }

/* ---------- 底部导航 ---------- */
/* 屏导航移出舞台，用 fixed 钉在视口最底边（不再对 screen-root 的定位上下文有依赖）：
   运营总览是长屏，跟着内容滚走就切不了屏。左右仍留 22px 与舞台对齐，
   下边不带圆角、不留缝，视觉上就是贴在页面底部的一条底栏。 */
.screen-nav {
  position: fixed; left: 22px; right: 22px; bottom: 0; z-index: 5;
  height: 62px; display: flex; align-items: center; justify-content: space-between;
  padding: 0 16px; border-radius: 10px 10px 0 0;
  border: 1px solid rgb(var(--scr-primary-rgb) / .2); border-bottom: none;
  background: linear-gradient(180deg, rgb(var(--scr-panel-rgb) / .88), rgb(var(--scr-panel-rgb) / .92));
  box-shadow: inset 0 2px 26px rgb(var(--scr-deep-rgb) / .22), 0 -2px 20px rgb(var(--scr-panel-rgb) / .7);
}
.nav-list { display: flex; gap: 6px; }
.nav-item {
  position: relative; display: flex; align-items: center; gap: 8px; height: 42px; padding: 0 22px;
  border: 1px solid transparent; border-radius: 6px; cursor: pointer; background: transparent;
  color: rgb(var(--scr-text-2-rgb)); font-size: 14px; letter-spacing: .6px; transition: all .25s;
}
.nav-item:hover { color: rgb(var(--scr-text-rgb)); background: rgb(var(--scr-deep-rgb) / .14); }
.nav-item.active {
  color: #ffffff; border-color: rgb(var(--scr-accent-rgb) / .45);
  background: linear-gradient(180deg, rgb(var(--scr-primary-rgb) / .5), rgb(var(--scr-deep-rgb) / .12));
  box-shadow: 0 0 20px rgb(var(--scr-primary-rgb) / .4), inset 0 0 14px rgb(var(--scr-primary-rgb) / .25);
}
.nav-item.active::before {
  content: ''; position: absolute; left: 14%; right: 14%; top: -1px; height: 2px;
  background: linear-gradient(90deg, transparent, rgb(var(--scr-accent-rgb)), transparent);
  box-shadow: 0 0 12px rgb(var(--scr-accent-rgb) / 1);
}
.nav-icon { font-size: 17px; }
.nav-meta { display: flex; align-items: center; gap: 12px; font-size: 12px; color: rgb(var(--scr-text-3-rgb)); letter-spacing: .4px; }
.nav-meta-sep { width: 1px; height: 12px; background: rgb(var(--scr-accent-rgb) / .35); }

/* ---------- 错误提示 ---------- */
.screen-error {
  position: absolute; left: 50%; top: 96px; transform: translateX(-50%); margin: 0;
  padding: 8px 16px; border-radius: 6px; background: rgb(var(--scr-danger-rgb) / .9); color: #fff; font-size: 13px; z-index: 5;
  box-shadow: 0 0 20px rgb(var(--scr-danger-rgb) / .5);
}

/* ============================================================
   旗舰驾驶舱布局（覆盖上面的三列均匀网格）
   参考大型实时数据大屏：顶部横幅 + 中心大场景 + 两侧悬浮信息栏。
   纯 CSS 显式定位，不改任何组件与后端数据口径。
   ============================================================ */
.panel-grid.overview-long {
  grid-template-columns: repeat(4, minmax(0, 1fr));
  grid-template-rows: 96px 200px 200px 200px 264px;
  gap: 14px;
}

/* ---- 组织版：地图占中心 2 列 × 3 行，两侧各挂 3 个信息面板，底部一条主视觉 ---- */
.panel-grid.overview-long.is-org > :nth-child(1) { grid-column: 1 / -1; grid-row: 1; }
.panel-grid.overview-long.is-org > :nth-child(2) { grid-column: 2 / 4; grid-row: 2 / 5; }
.panel-grid.overview-long.is-org > :nth-child(3) { grid-column: 1; grid-row: 2; }
.panel-grid.overview-long.is-org > :nth-child(4) { grid-column: 1; grid-row: 3; }
.panel-grid.overview-long.is-org > :nth-child(5) { grid-column: 1; grid-row: 4; }
.panel-grid.overview-long.is-org > :nth-child(6) { grid-column: 4; grid-row: 2; }
.panel-grid.overview-long.is-org > :nth-child(7) { grid-column: 4; grid-row: 3; }
.panel-grid.overview-long.is-org > :nth-child(8) { grid-column: 4; grid-row: 4; }
.panel-grid.overview-long.is-org > :nth-child(9) { grid-column: 1 / 4; grid-row: 5; }
.panel-grid.overview-long.is-org > :nth-child(10) { grid-column: 4; grid-row: 5; }

/* ---- 个人版：同样中心大场景，底部放主视觉 + 状态构成 + 最近流程 ---- */
.panel-grid.overview-long.is-personal > :nth-child(1) { grid-column: 1 / -1; grid-row: 1; }
.panel-grid.overview-long.is-personal > :nth-child(2) { grid-column: 2 / 4; grid-row: 2 / 5; }
.panel-grid.overview-long.is-personal > :nth-child(3) { grid-column: 1; grid-row: 2; }
.panel-grid.overview-long.is-personal > :nth-child(4) { grid-column: 1; grid-row: 3; }
.panel-grid.overview-long.is-personal > :nth-child(5) { grid-column: 1; grid-row: 4; }
.panel-grid.overview-long.is-personal > :nth-child(6) { grid-column: 4; grid-row: 2; }
.panel-grid.overview-long.is-personal > :nth-child(7) { grid-column: 4; grid-row: 3; }
.panel-grid.overview-long.is-personal > :nth-child(8) { grid-column: 4; grid-row: 4; }
.panel-grid.overview-long.is-personal > :nth-child(9) { grid-column: 1 / 3; grid-row: 5; }
.panel-grid.overview-long.is-personal > :nth-child(10) { grid-column: 3; grid-row: 5; }
.panel-grid.overview-long.is-personal > :nth-child(11) { grid-column: 4; grid-row: 5; }

/* 显式定位后，span 类的自动跨列不再需要；地图在窄栏里把排行收窄 */
.panel-grid.overview-long .map-panel .region-rank { flex-basis: 220px; }
.panel-grid.overview-long.is-org > :nth-child(2),
.panel-grid.overview-long.is-personal > :nth-child(2) {
  border-color: rgb(var(--scr-accent-rgb) / .38);
  box-shadow: 0 0 40px rgb(var(--scr-primary-rgb) / .16), inset 0 0 40px rgb(var(--scr-deep-rgb) / .3);
}

/* ---- 顶部标题横幅：加厚发光与两侧光翼，做成 LIVE 大屏的仪式感 ---- */
.screen-header { height: 96px; }
.hdr-title {
  font-size: 34px; letter-spacing: 6px;
  background: linear-gradient(180deg, #ffffff 12%, rgb(var(--scr-accent-rgb)) 62%, rgb(var(--scr-primary-rgb)) 100%);
  -webkit-background-clip: text; background-clip: text; -webkit-text-fill-color: transparent;
  filter: drop-shadow(0 0 14px rgb(var(--scr-accent-rgb) / .55));
  animation: hdrBreathe 4s ease-in-out infinite;
}
@keyframes hdrBreathe {
  0%, 100% { filter: drop-shadow(0 0 10px rgb(var(--scr-accent-rgb) / .45)); }
  50% { filter: drop-shadow(0 0 22px rgb(var(--scr-accent-rgb) / .8)); }
}
.hdr-wing {
  height: 3px;
  background: linear-gradient(90deg, transparent, rgb(var(--scr-accent-rgb)), rgb(var(--scr-primary-rgb)));
  box-shadow: 0 0 14px rgb(var(--scr-accent-rgb) / .8);
}
.hdr-en { letter-spacing: 3px; color: rgb(var(--scr-accent-rgb) / .75); }

/* ---- KPI 卡：更大数字 + 底部流光条，突出"实时" ---- */
.panel-grid.overview-long .kpi-card { padding: 12px 20px; }
.panel-grid.overview-long .kpi-value { font-size: 30px; }
.kpi-card::after {
  content: ''; position: absolute; left: 0; right: 0; bottom: 0; height: 2px;
  background: linear-gradient(90deg, transparent, var(--tone), transparent);
  opacity: .75;
}

/* ============================================================
   审批专项 · 驾驶舱重排：中心热力大场景 + 右侧排行 + 底部漏斗
   ============================================================ */
.panel-grid.approval-screen {
  height: auto;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  grid-template-rows: 96px 320px 300px 300px;
  grid-auto-rows: 300px;
}
/* 组织版：热力图占中心 3 列 × 1 行，TOP10 挂右侧；漏斗横贯整行做主视觉 */
.panel-grid.approval-screen.is-org > :nth-child(1) { grid-column: 1 / -1; grid-row: 1; }
.panel-grid.approval-screen.is-org > :nth-child(2) { grid-column: 1 / 4; grid-row: 2; }
.panel-grid.approval-screen.is-org > :nth-child(3) { grid-column: 4; grid-row: 2; }
.panel-grid.approval-screen.is-org > :nth-child(4) { grid-column: 1 / -1; grid-row: 3; }
.panel-grid.approval-screen.is-org > :nth-child(5) { grid-column: 1 / 3; grid-row: 4; }
.panel-grid.approval-screen.is-org > :nth-child(6) { grid-column: 3 / 5; grid-row: 4; }
/* 个人版同样节奏 */
.panel-grid.approval-screen.is-personal > :nth-child(1) { grid-column: 1 / -1; grid-row: 1; }
.panel-grid.approval-screen.is-personal > :nth-child(2) { grid-column: 1 / 4; grid-row: 2; }
.panel-grid.approval-screen.is-personal > :nth-child(3) { grid-column: 4; grid-row: 2; }
.panel-grid.approval-screen.is-personal > :nth-child(4) { grid-column: 1 / -1; grid-row: 3; }
.panel-grid.approval-screen.is-personal > :nth-child(5) { grid-column: 1 / 3; grid-row: 4; }
.panel-grid.approval-screen.is-personal > :nth-child(6) { grid-column: 3 / 5; grid-row: 4; }
/* 热力图中心场景加发光边框 */
.panel-grid.approval-screen > :nth-child(2) {
  border-color: rgb(var(--scr-accent-rgb) / .38);
  box-shadow: 0 0 32px rgb(var(--scr-primary-rgb) / .14), inset 0 0 32px rgb(var(--scr-deep-rgb) / .28);
}
</style>
