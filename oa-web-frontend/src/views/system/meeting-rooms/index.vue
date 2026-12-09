<!--
  演示功能7 配套页：物理会议室管理（aoa_meeting_room / aoa_meeting_room_device）
  维护会议室名称、容量、设备与状态；线上会议不使用这里的资源。
  接口：/api/system/meeting-rooms（oa-cloud-system）
-->
<template>
  <!-- 保留 meeting-room-page 别名：全局 index.scss 里按主题给这个页面打的补丁（上传框、表格等）还能生效 -->
  <div class="page-container meeting-room-page meeting-page">
    <div class="page-header">
      <div>
        <h2>会议管理</h2>
        <p>会议室预定时间轴、楼层使用、设备就绪、冲突提醒与会前台账（会议助手已并入）</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" circle title="刷新" @click="refreshAll" />
        <el-button :icon="FullScreen" circle title="全屏" @click="fullscreen" />
      </div>
    </div>

    <el-tabs v-model="activeTab" class="meeting-tabs">
      <!-- ============ 总览 ============ -->
      <el-tab-pane label="会议室总览" name="overview">
        <div class="overview-toolbar card-box">
          <el-date-picker
            v-model="timelineDate" type="date" value-format="YYYY-MM-DD"
            placeholder="查看日期" style="width:170px" @change="loadOverview"
          />
          <span class="stat-text">
            共 <b>{{ timelineRooms.length }}</b> 间会议室 · 当天 <b>{{ timelineMeetings.length }}</b> 场会议
            <template v-if="conflictPairs.length"> · <em class="warn">冲突 {{ conflictPairs.length }} 处</em></template>
          </span>
        </div>

        <!-- 会议室预定甘特图 -->
        <section class="card-box gantt-card">
          <div class="card-head">
            <h3>会议室预定</h3>
            <span class="card-sub">gantt · 08:00 - 18:00</span>
            <div class="head-legend">
              <span class="lg lg-done" />已结束
              <span class="lg lg-ongoing" />进行中
              <span class="lg lg-upcoming" />未开始
              <span class="lg lg-minutes" />含 AI 纪要
            </div>
            <el-button v-if="can('meeting:assistant')" type="primary" size="small" :icon="Plus" @click="openBooking">预约线上会议</el-button>
          </div>
          <el-skeleton v-if="overviewLoading" :rows="4" animated />
          <div v-else-if="!timelineRooms.length" class="empty-hint">暂无会议室档案，请先在「会议室档案」中维护</div>
          <div v-else class="gantt">
            <div class="gantt-axis">
              <div class="gantt-room-cell" />
              <div class="gantt-scale">
                <span v-for="h in hours" :key="h" class="scale-tick" :style="{ left: tickLeft(h) }">{{ h }}:00</span>
              </div>
            </div>
            <div
              v-for="room in timelineRooms" :key="room.roomId"
              class="gantt-row" :class="{ focused: focusedRoomId === room.roomId }"
            >
              <div class="gantt-room-cell">
                <span class="room-name" :title="room.roomName">{{ room.roomName }}</span>
                <span class="room-meta">
                  <el-tag size="small" type="info">{{ room.capacity }}人</el-tag>
                  <el-tag v-if="room.floorNo" size="small" effect="plain">{{ room.floorNo }}</el-tag>
                </span>
              </div>
              <div class="gantt-track">
                <i v-for="h in hours" :key="'g' + h" class="gantt-grid" :style="{ left: tickLeft(h) }" />
                <i v-if="isToday" class="gantt-now" :style="{ left: nowLeft }" />
                <div
                  v-for="m in meetingsOf(room.roomId)" :key="m.meetingId"
                  class="gantt-block" :class="[toneOf(m), { 'has-minutes': m.hasMinutes }]"
                  :style="blockStyle(m)" :title="blockTitle(m)"
                  @click="openMeeting(m)"
                >
                  <span class="block-text">{{ m.theme }}</span>
                  <i v-if="m.hasMinutes" class="minutes-dot" />
                </div>
              </div>
            </div>
          </div>
        </section>

        <div class="grid-half">
          <!-- 楼层会议室使用情况 -->
          <section class="card-box">
            <div class="card-head">
              <h3>楼层会议室使用情况</h3>
              <span class="card-sub">occupancy by floor</span>
            </div>
            <div class="floor-stats">
              <span><i class="dot dot-free" />空闲 <b>{{ occupancy.free }}</b></span>
              <span><i class="dot dot-busy" />使用中 <b>{{ occupancy.busy }}</b></span>
              <span><i class="dot dot-soon" />即将开始 <b>{{ occupancy.soon }}</b></span>
              <span><i class="dot dot-mt" />维护中 <b>{{ occupancy.maintenance }}</b></span>
            </div>
            <div v-if="!floors.length" class="empty-hint">暂无会议室档案</div>
            <div v-else class="floors">
              <div v-for="floor in floors" :key="floor.name" class="floor-row">
                <div class="floor-tag-col">
                  <span class="floor-tag">{{ floor.name }}</span>
                  <span class="floor-rooms">{{ floor.rooms.length }} 间</span>
                </div>
                <div class="iso-scene" :style="{ '--rows': Math.ceil(floor.rooms.length / 3) }">
                  <div class="iso-plate">
                    <button
                      v-for="room in floor.rooms" :key="room.roomId"
                      type="button"
                      class="iso-tile" :class="'st-' + roomState(room)"
                      :style="{ '--h': extrudeOf(room) + 'px' }"
                      :title="`${room.roomName} · ${roomStateLabel(room)}`"
                      @click="openMeeting(nextMeetingOf(room.roomId))"
                    >
                      <span class="cube">
                        <i class="face face-top" />
                        <i class="face face-south" />
                        <i class="face face-west" />
                      </span>
                      <span class="iso-label">{{ room.roomName }}</span>
                    </button>
                  </div>
                </div>
              </div>
            </div>
          </section>

          <!-- 会议设备就绪状态 -->
          <section class="card-box">
            <div class="card-head">
              <h3>会议设备就绪状态</h3>
              <span class="card-sub">device readiness</span>
            </div>
            <div v-if="!deviceSummary.length" class="empty-hint">暂无设备台账，可在「会议室档案 - 编辑」中维护</div>
            <ul v-else class="device-list">
              <li v-for="d in deviceSummary" :key="d.deviceType">
                <div class="device-top">
                  <span class="device-name">{{ d.deviceType }}</span>
                  <span class="device-count" :class="{ abnormal: d.abnormalCount > 0 }">
                    {{ d.totalCount - d.abnormalCount }}/{{ d.totalCount }} 正常
                  </span>
                </div>
                <div class="device-bar">
                  <i :style="{ width: deviceOkRate(d) + '%' }" />
                </div>
                <div class="device-foot">
                  <span>覆盖 {{ d.roomCount }} 间会议室</span>
                  <el-tag v-if="d.abnormalCount > 0" size="small" type="danger" effect="plain">
                    {{ d.abnormalCount }} 件异常
                  </el-tag>
                  <el-tag v-else size="small" type="success" effect="plain">全部就绪</el-tag>
                </div>
              </li>
            </ul>
          </section>

          <!-- 预定冲突提醒 -->
          <section class="card-box">
            <div class="card-head">
              <h3>预定冲突提醒</h3>
              <span class="card-sub">double booking</span>
              <el-tag size="small" :type="conflictPairs.length ? 'danger' : 'success'" effect="plain">
                {{ conflictPairs.length ? conflictPairs.length + ' 处冲突' : '无冲突' }}
              </el-tag>
            </div>
            <div v-if="!conflictPairs.length" class="empty-hint">当天没有时间重叠的预定</div>
            <ul v-else class="conflict-list-card">
              <li v-for="(c, i) in conflictPairs" :key="i">
                <div class="conflict-head">
                  <span class="conflict-room">{{ c.roomName }}</span>
                  <span class="conflict-time">{{ overlapRange(c) }}</span>
                </div>
                <div class="conflict-pair">
                  <span class="conflict-item" @click="openMeeting({ meetingId: c.firstMeetingId })">
                    《{{ c.firstTheme }}》 {{ timeLabel(c.firstStartTime) }} - {{ timeLabel(c.firstEndTime) }}
                  </span>
                  <span class="conflict-vs">冲突</span>
                  <span class="conflict-item" @click="openMeeting({ meetingId: c.secondMeetingId })">
                    《{{ c.secondTheme }}》 {{ timeLabel(c.secondStartTime) }} - {{ timeLabel(c.secondEndTime) }}
                  </span>
                </div>
                <el-button link type="primary" @click="openMeeting({ meetingId: c.secondMeetingId })">去处理</el-button>
              </li>
            </ul>
          </section>

          <!-- 即将开始的会议 -->
          <section class="card-box">
            <div class="card-head">
              <h3>即将开始的会议</h3>
              <span class="card-sub">next 24h</span>
            </div>
            <div v-if="!upcoming.length" class="empty-hint">未来 24 小时没有预定的会议</div>
            <ul v-else class="upcoming-list">
              <li v-for="m in upcoming" :key="m.meetingId">
                <span class="up-time">{{ timeLabel(m.startTime) }} - {{ timeLabel(m.endTime) }}</span>
                <div class="up-main">
                  <span class="up-theme" @click="openMeeting(m)">{{ m.theme }}</span>
                  <span class="up-meta">{{ m.roomName }} · {{ m.participantCount }} 人 · 主持 {{ m.hostName || '—' }}</span>
                </div>
                <el-tag size="small" :type="upcomingTagType(m)" effect="dark">
                  {{ upcomingLabel(m) }}
                </el-tag>
              </li>
            </ul>
          </section>
        </div>
      </el-tab-pane>

      <!-- ============ 会议室档案 ============ -->
      <el-tab-pane label="会议室档案" name="rooms">
        <div class="filter-panel card-box">
          <el-form :inline="true" :model="filters" @submit.prevent="loadPage">
            <el-form-item label="会议室名称">
              <el-input v-model="filters.roomName" clearable placeholder="请输入会议室名称" @keyup.enter="loadPage" />
            </el-form-item>
            <el-form-item label="会议室类型">
              <el-select v-model="filters.roomType" clearable placeholder="全部" style="width:160px">
                <el-option label="培训室" value="培训室" />
                <el-option label="多功能厅" value="多功能厅" />
                <el-option label="内部会议室" value="内部会议室" />
              </el-select>
            </el-form-item>
            <el-form-item label="可用状态">
              <el-select v-model="filters.availableStatus" clearable placeholder="全部" style="width:140px">
                <el-option label="正常" value="NORMAL" />
                <el-option label="维修中" value="MAINTENANCE" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button @click="resetFilters">重置</el-button>
              <el-button type="primary" :icon="Search" @click="loadPage">搜索</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div class="toolbar card-box">
          <div class="toolbar-left">
            <el-button v-if="can('meeting:room:create')" type="primary" :icon="Plus" @click="openCreate">新增会议室</el-button>
            <el-button v-if="can('meeting:room:export')" :icon="Download" @click="exportFile">导出</el-button>
            <el-button v-if="can('meeting:room:delete')" :disabled="!selected.length" :icon="Delete" @click="batchDelete">批量删除</el-button>
          </div>
          <span class="result-count">共 {{ total }} 条</span>
        </div>

        <div class="table-panel card-box">
          <el-table v-loading="loading" :data="rows" border stripe @selection-change="selected = $event">
            <el-table-column v-if="can('meeting:room:delete')" type="selection" width="48" />
            <el-table-column label="会议室图片" width="110" align="center">
              <template #default="{ row }">
                <el-avatar v-if="row.imageUrl" :src="row.imageUrl" shape="square" :size="60" fit="cover" />
                <span v-else class="no-image">暂无图片</span>
              </template>
            </el-table-column>
            <el-table-column prop="roomName" label="会议室名称" min-width="150" show-overflow-tooltip />
            <el-table-column prop="capacity" label="坐席数" width="80" align="center" />
            <el-table-column prop="floorNo" label="楼层" width="80" align="center">
              <template #default="{ row }">{{ row.floorNo || '—' }}</template>
            </el-table-column>
            <el-table-column prop="roomType" label="会议室类型" width="110" align="center" />
            <el-table-column prop="location" label="会议室位置" min-width="140" show-overflow-tooltip />
            <el-table-column prop="managerName" label="负责人" width="110" />
            <el-table-column prop="contactPhone" label="联系方式" width="130" />
            <el-table-column label="可用状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag :type="row.availableStatus === 'MAINTENANCE' ? 'warning' : 'success'" size="small">
                  {{ row.availableStatus === 'MAINTENANCE' ? '维修中' : '正常' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="允许预定" width="90" align="center">
              <template #default="{ row }">{{ row.allowBooking ? '是' : '否' }}</template>
            </el-table-column>
            <el-table-column label="需审批" width="80" align="center">
              <template #default="{ row }">{{ row.needApproval ? '是' : '否' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="220" fixed="right" align="center">
              <template #default="{ row }">
                <el-button link type="primary" :icon="View" @click="viewRoomTimeline(row)">查看预定</el-button>
                <el-button v-if="can('meeting:room:update')" link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
                <el-button v-if="can('meeting:room:delete')" link type="danger" :icon="Delete" @click="remove(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty><el-empty description="暂无会议室" /></template>
          </el-table>
          <div class="pagination">
            <el-pagination v-model:current-page="page.current" v-model:page-size="page.size" layout="total, sizes, prev, pager, next" :total="total" :page-sizes="[10,20,50,100]" @current-change="loadPage" @size-change="loadPage" />
          </div>
        </div>
      </el-tab-pane>

      <!-- ============ 线上会议 ============ -->
      <el-tab-pane name="online">
        <template #label>
          <span>线上会议</span>
          <el-badge v-if="liveMeetingBadge" :value="liveMeetingBadge" class="meeting-tab-badge" />
        </template>
        <div class="toolbar card-box">
          <div class="toolbar-left">
            <el-button v-if="can('meeting:assistant')" type="primary" :icon="Plus" @click="openBooking">预约线上会议</el-button>
          </div>
          <span class="result-count">共 {{ onlineTotal }} 条</span>
        </div>

        <div class="table-panel card-box">
          <el-table v-loading="onlineLoading" :data="onlineRows" border stripe>
            <el-table-column label="会议号" width="200">
              <template #default="{ row }">
                <template v-if="row.meetingNo">
                  <span class="meeting-no">{{ row.meetingNo }}</span>
                  <el-button link type="primary" size="small" @click="copyText(row.meetingNo)">复制</el-button>
                </template>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column prop="theme" label="主题" min-width="180" show-overflow-tooltip />
            <el-table-column label="时间" width="200">
              <template #default="{ row }">{{ row.startTime }} - {{ row.endTime }}</template>
            </el-table-column>
            <el-table-column label="主持人" width="110">
              <template #default="{ row }">{{ row.hostName || '—' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="statusUi(row.status).type">{{ statusUi(row.status).label }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="300" fixed="right" align="center">
              <template #default="{ row }">
                <el-button link type="primary" :icon="VideoCamera" :disabled="['CANCELLED', 'ENDED'].includes(row.status)" @click="enterLive(row)">进入会议</el-button>
                <el-button link type="primary" :icon="View" @click="openMeeting(row)">详情</el-button>
                <el-button
                  v-if="canCancelOnline(row)" link type="danger" :icon="Delete"
                  :loading="row.cancelling" @click="cancelOnline(row)"
                >取消会议</el-button>
              </template>
            </el-table-column>
            <template #empty><el-empty description="还没有线上会议，点上方「预约线上会议」创建" /></template>
          </el-table>
          <div class="pagination">
            <el-pagination
              v-model:current-page="onlinePage.current" v-model:page-size="onlinePage.size"
              layout="total, sizes, prev, pager, next" :total="onlineTotal" :page-sizes="[10,20,50]"
              @current-change="loadOnline" @size-change="loadOnline"
            />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 会议室档案：新增 / 编辑 -->
    <el-dialog v-model="dialog.visible" :title="dialog.mode === 'create' ? '新增会议室' : '编辑会议室'" width="760px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="会议室名称" prop="roomName">
              <el-input v-model="form.roomName" maxlength="120" placeholder="请输入会议室名称" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="会议室编码" prop="roomCode">
              <el-input v-model="form.roomCode" maxlength="60" placeholder="请输入会议室编码" :disabled="dialog.mode === 'edit'" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="坐席数" prop="capacity">
              <el-input-number v-model="form.capacity" :min="1" :max="9999" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="会议室类型" prop="roomType">
              <el-select v-model="form.roomType" style="width:100%">
                <el-option label="培训室" value="培训室" />
                <el-option label="多功能厅" value="多功能厅" />
                <el-option label="内部会议室" value="内部会议室" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="会议室位置">
              <el-input v-model="form.location" maxlength="160" placeholder="请输入会议室位置" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="所在楼层">
              <el-input v-model="form.floorNo" maxlength="20" placeholder="如 3F / B1" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="负责人">
              <el-input v-model="form.managerName" maxlength="80" placeholder="请输入负责人姓名" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="联系方式">
              <el-input v-model="form.contactPhone" maxlength="40" placeholder="请输入联系方式" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="可用状态">
              <el-select v-model="form.availableStatus" style="width:100%">
                <el-option label="正常" value="NORMAL" />
                <el-option label="维修中" value="MAINTENANCE" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="允许预定">
              <el-switch v-model="form.allowBooking" active-text="是" inactive-text="否" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="设备台账">
              <div class="device-editor">
                <div v-for="(d, i) in form.deviceRows" :key="i" class="device-row">
                  <el-select v-model="d.deviceType" filterable allow-create default-first-option placeholder="设备类型" style="width:150px">
                    <el-option v-for="t in DEVICE_TYPES" :key="t" :label="t" :value="t" />
                  </el-select>
                  <span class="device-field">共<el-input-number v-model="d.totalCount" :min="1" :max="99" controls-position="right" size="small" style="width:96px" />件</span>
                  <span class="device-field">异常<el-input-number v-model="d.abnormalCount" :min="0" :max="d.totalCount" controls-position="right" size="small" style="width:96px" />件</span>
                  <el-input v-model="d.remark" placeholder="异常说明" style="flex:1" />
                  <el-button :icon="Delete" circle plain type="danger" size="small" @click="form.deviceRows.splice(i, 1)" />
                </div>
                <el-button size="small" :icon="Plus" @click="addDeviceRow">添加设备</el-button>
              </div>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="会议室图片">
              <el-upload
                v-if="dialog.visible"
                class="room-image-uploader"
                :show-file-list="false"
                :http-request="uploadImage"
                accept="image/*"
              >
                <img v-if="form.imageUrl" :src="form.imageUrl" class="room-preview" />
                <div v-else class="upload-placeholder">
                  <el-icon><Plus /></el-icon>
                  <span>上传图片</span>
                </div>
              </el-upload>
              <el-input v-if="form.imageUrl" v-model="form.imageUrl" style="margin-top:8px" placeholder="图片URL" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="备注">
              <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" placeholder="请输入备注" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.loading" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <!-- 预定会议 -->
    <el-dialog v-model="booking.visible" title="预约线上会议" width="500px">
      <el-form label-width="80px">
        <el-form-item label="主题" required>
          <el-input v-model="booking.theme" maxlength="100" placeholder="会议主题" />
        </el-form-item>
        <el-form-item label="时间" required>
          <el-date-picker
            v-model="booking.timeRange" type="datetimerange"
            value-format="YYYY-MM-DD HH:mm:ss"
            start-placeholder="开始时间" end-placeholder="结束时间"
            style="width:100%" @change="checkBookingConflict"
          />
        </el-form-item>
        <el-form-item label="主持人" required>
          <el-select v-model="booking.hostUserId" filterable placeholder="选择主持人" style="width:100%">
            <el-option v-for="u in userOptions" :key="u.userId" :label="u.userRealname || u.userName" :value="u.userId" />
          </el-select>
        </el-form-item>
        <el-form-item label="参会人">
          <el-select v-model="booking.participantIds" multiple filterable collapse-tags placeholder="选择参会人（可多选）" style="width:100%">
            <el-option v-for="u in userOptions" :key="u.userId" :label="u.userRealname || u.userName" :value="u.userId" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="booking.visible = false">取消</el-button>
        <el-button type="primary" :loading="booking.loading" @click="submitBooking">立即预约</el-button>
      </template>
    </el-dialog>

    <!-- 会议详情 + AI 会议纪要 -->
    <el-drawer v-model="meetingDrawer.visible" :title="meetingDrawer.data?.theme || '会议详情'" size="520px">
      <el-skeleton v-if="meetingDrawer.loading" :rows="5" animated />
      <template v-else-if="meetingDrawer.data">
        <div class="meeting-detail">
          <p><span>会议室</span>{{ meetingDrawer.data.roomName || '—' }}</p>
          <p><span>时间</span>{{ timeLabel(meetingDrawer.data.startTime) }} - {{ timeLabel(meetingDrawer.data.endTime) }}</p>
          <p><span>主持人</span>{{ meetingDrawer.data.hostName || '—' }}</p>
          <p><span>参会人</span>{{ meetingDrawer.data.participantCount ?? 0 }} 人</p>
          <p v-if="meetingDrawer.data.meetingNo"><span>会议号</span>
            <span class="meeting-no">{{ meetingDrawer.data.meetingNo }}</span>
            <el-button link type="primary" size="small" @click="copyText(meetingDrawer.data.meetingNo)">复制</el-button>
          </p>
          <p><span>状态</span>
            <el-tag size="small" :type="statusUi(meetingDrawer.data.status).type">
              {{ statusUi(meetingDrawer.data.status).label }}
            </el-tag>
          </p>
        </div>

        <el-divider content-position="left">AI 会议纪要</el-divider>
        <el-input
          v-model="meetingDrawer.rawText" type="textarea" :rows="5"
          placeholder="粘贴会议录音转写或手写记录，留空则按会议主题与时间生成"
        />
        <div class="minutes-actions">
          <el-button :icon="Microphone" :type="asr.recording ? 'danger' : 'default'" @click="toggleRecord">
            {{ asr.recording ? `录音中 ${asr.seconds}s · 点击结束` : '会议录音' }}
          </el-button>
          <el-button :icon="Upload" :loading="asr.transcribing" @click="pickAudioFile">上传录音文件</el-button>
          <el-button :icon="VideoCamera" @click="enterLive(meetingDrawer.data)">进入线上会议</el-button>
          <el-button type="primary" :loading="meetingDrawer.generating" :disabled="asr.transcribing" @click="generateMinutes">生成纪要</el-button>
        </div>
        <p v-if="asr.hint" class="asr-hint">{{ asr.hint }}</p>
        <input ref="audioFileRef" type="file" accept="audio/*" hidden @change="onAudioFile" />
        <pre v-if="meetingDrawer.minutes" class="minutes-content">{{ meetingDrawer.minutes }}</pre>
        <ul v-if="meetingDrawer.actionItems.length" class="action-items">
          <li v-for="(it, i) in meetingDrawer.actionItems" :key="i">{{ it.content }}</li>
        </ul>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Edit, Delete, View, Download, Refresh, FullScreen, Microphone, Upload, VideoCamera } from '@element-plus/icons-vue'
import { createRecorder, transcribeAudio, voiceBlockReason, describeMicError } from '@/utils/audio-asr'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import { fileUploadApi } from '@/api/file'
import {
  meetingRoomPageApi, meetingRoomCreateApi, meetingRoomUpdateApi, meetingRoomDeleteApi,
  meetingRoomBatchDeleteApi, meetingRoomExportApi,
  meetingRoomDevicesApi, meetingRoomDevicesSaveApi, meetingDeviceSummaryApi,
  meetingDetailApi, meetingGenerateMinutesApi,
  meetingTimelineApi, meetingConflictPairsApi, meetingUpcomingApi,
  meetingCreateApi, meetingConflictsApi, userOptionsApi, meetingPageApi,
  meetingCancelApi
} from '@/api/system'

const userStore = useUserStore()
const notifStore = useNotificationStore()
const router = useRouter()
const can = code => userStore.hasPermission(code)

/** 跳到线上参会页：优先用后端生成的会议号，展示数据只有会议 ID 时退回 M{id} 兜底 */
function enterLive (meeting) {
  const code = meeting?.meetingNo || (meeting?.meetingId ? `M${meeting.meetingId}` : '')
  router.push({ path: '/system/meeting-live', query: code ? { code } : {} })
}

/* ---------------- 时间轴常量 ---------------- */
const START_HOUR = 8
const END_HOUR = 18
const RANGE_MINUTES = (END_HOUR - START_HOUR) * 60
const SOON_MINUTES = 30
const DEVICE_TYPES = ['投影仪', '电视', '电脑', '麦克风', '音响', '遥控器', '白板', '视频会议终端']

const hours = computed(() => {
  const list = []
  for (let h = START_HOUR; h <= END_HOUR; h++) list.push(h)
  return list
})

/** 后端时间是 '2026-10-15 09:00:00'，不带时区，浏览器按本地时区解析 */
function parseDate (value) {
  if (!value) return null
  const text = String(value).trim().replace(' ', 'T')
  const parsed = new Date(text)
  return Number.isNaN(parsed.getTime()) ? null : parsed
}
function timeLabel (value) {
  const d = value instanceof Date ? value : parseDate(value)
  if (!d) return '—'
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}
/** 相对 08:00 的分钟数（用于甘特图定位） */
function minutesOffset (value) {
  const d = parseDate(value)
  if (!d) return 0
  return (d.getHours() - START_HOUR) * 60 + d.getMinutes()
}
function tickLeft (hour) {
  return ((hour - START_HOUR) * 60 / RANGE_MINUTES * 100) + '%'
}
function blockStyle (m) {
  const start = Math.max(0, minutesOffset(m.startTime))
  const end = Math.min(RANGE_MINUTES, Math.max(start + 5, minutesOffset(m.endTime)))
  return {
    left: (start / RANGE_MINUTES * 100) + '%',
    width: ((end - start) / RANGE_MINUTES * 100) + '%'
  }
}
function blockTitle (m) {
  return `${m.theme}\n${timeLabel(m.startTime)} - ${timeLabel(m.endTime)}\n主持人：${m.hostName || '—'}`
}

/* ---------------- 总览数据 ---------------- */
const activeTab = ref('overview')

/** 「线上会议」页签角标：与侧栏父菜单共用同一份未结束会议数，会议到点结束由后端归零 */
const liveMeetingBadge = computed(() => {
  const n = notifStore.liveMeetingCount
  return n > 99 ? '99+' : n
})

/* ---------------- 线上会议列表 ---------------- */
const onlineLoading = ref(false)
const onlineRows = ref([])
const onlinePage = reactive({ current: 1, size: 10 })
const onlineTotal = ref(0)

/** 状态由后端按时间派生：已预约 → 进行中 → 已结束；CANCELLED 是人工取消 */
const STATUS_UI = {
  PLANNED: { label: '已预约', type: 'primary' },
  ONGOING: { label: '进行中', type: 'success' },
  ENDED: { label: '已结束', type: 'info' },
  CANCELLED: { label: '已取消', type: 'danger' }
}
const statusUi = s => STATUS_UI[s] || { label: s || '—', type: 'info' }

async function loadOnline () {
  onlineLoading.value = true
  try {
    const res = await meetingPageApi({
      current: onlinePage.current, size: onlinePage.size, meetingMode: 'ONLINE'
    })
    onlineRows.value = res?.records || []
    onlineTotal.value = Number(res?.total) || 0
  } catch {
    onlineRows.value = []
    onlineTotal.value = 0
  } finally {
    onlineLoading.value = false
  }
}
// 切到该页签才拉数据，避免进页面就多打一次接口
watch(activeTab, tab => { if (tab === 'online') loadOnline() })

/** 只有主持人本人、且会议未取消/未结束，才显示取消入口。 */
function canCancelOnline (row) {
  const currentUserId = userStore.userInfo?.userId
  return row?.hostUserId != null
    && currentUserId != null
    && String(row.hostUserId) === String(currentUserId)
    && !['CANCELLED', 'ENDED'].includes(row.status)
}

/** 主持人取消会议：二次确认后软取消，参会人的邀请会随会议状态一起失效。 */
async function cancelOnline (row) {
  if (!row?.meetingId || row.cancelling) return
  try {
    await ElMessageBox.confirm(
      `确定取消「${row.theme}」这场线上会议吗？取消后会议号将失效，参会人无法再进入。`,
      '取消线上会议',
      { type: 'warning', confirmButtonText: '确认取消', cancelButtonText: '再想想' }
    )
  } catch (_) { return }
  row.cancelling = true
  try {
    await meetingCancelApi(row.meetingId)
    ElMessage.success('会议已取消')
    await loadOnline()
    notifStore.refreshLiveMeetings()
  } catch (error) {
    ElMessage.error(error.message || '取消会议失败')
  } finally {
    row.cancelling = false
  }
}

const overviewLoading = ref(false)
const nowTick = ref(Date.now())
let tickTimer
/** 本地日历日期，不能用 toISOString（UTC 会把凌晨算成前一天） */
function localDate (date) {
  const pad = n => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}
const todayStr = localDate(new Date())
const timelineDate = ref(todayStr)
const timelineRooms = ref([])
const timelineMeetings = ref([])
const conflictPairs = ref([])
const upcoming = ref([])
const deviceSummary = ref([])
const focusedRoomId = ref(null)

const isToday = computed(() => timelineDate.value === todayStr)
const nowLeft = computed(() => {
  const now = new Date(nowTick.value)
  const minutes = (now.getHours() - START_HOUR) * 60 + now.getMinutes()
  if (minutes < 0 || minutes > RANGE_MINUTES) return '-10px'
  return (minutes / RANGE_MINUTES * 100) + '%'
})

function meetingsOf (roomId) {
  return timelineMeetings.value.filter(m => m.roomId === roomId)
}
function nextMeetingOf (roomId) {
  const list = meetingsOf(roomId).slice()
    .sort((a, b) => (parseDate(a.startTime)?.getTime() ?? 0) - (parseDate(b.startTime)?.getTime() ?? 0))
  const now = nowTick.value
  return list.find(m => (parseDate(m.endTime)?.getTime() ?? 0) >= now) || list[list.length - 1]
}
/** 按时间判定时段：done / ongoing / upcoming */
function toneOf (m) {
  const now = nowTick.value
  const start = parseDate(m.startTime)?.getTime()
  const end = parseDate(m.endTime)?.getTime()
  if (start == null || end == null) return 'upcoming'
  if (now < start) return 'upcoming'
  if (now > end) return 'done'
  return 'ongoing'
}
/** 房间当前状态：maintenance / busy / soon / free */
function roomState (room) {
  if (room.availableStatus === 'MAINTENANCE') return 'mt'
  const now = nowTick.value
  const list = meetingsOf(room.roomId)
  if (list.some(m => {
    const start = parseDate(m.startTime)?.getTime()
    const end = parseDate(m.endTime)?.getTime()
    return start != null && end != null && start <= now && now <= end
  })) return 'busy'
  const next = list
    .map(m => parseDate(m.startTime)?.getTime())
    .filter(t => t != null && t > now)
    .sort((a, b) => a - b)[0]
  if (next != null && next - now <= SOON_MINUTES * 60000) return 'soon'
  return 'free'
}
function roomStateLabel (room) {
  return { mt: '维护中', busy: '使用中', soon: '即将开始', free: '空闲' }[roomState(room)]
}
/** 3D 楼层：不同状态给不同的"挤出高度"，堆出高低错落的天际线 */
function extrudeOf (room) {
  return { busy: 34, mt: 26, soon: 20, free: 9 }[roomState(room)] ?? 9
}
const occupancy = computed(() => {
  const result = { free: 0, busy: 0, soon: 0, maintenance: 0 }
  timelineRooms.value.forEach(room => {
    const state = roomState(room)
    if (state === 'mt') result.maintenance++
    else if (state === 'busy') result.busy++
    else if (state === 'soon') result.soon++
    else result.free++
  })
  return result
})
const floors = computed(() => {
  const map = new Map()
  timelineRooms.value.forEach(room => {
    const key = room.floorNo || '未标注'
    if (!map.has(key)) map.set(key, [])
    map.get(key).push(room)
  })
  return [...map.entries()]
    .sort((a, b) => {
      if (a[0] === '未标注') return 1
      if (b[0] === '未标注') return -1
      return parseInt(b[0], 10) - parseInt(a[0], 10)
    })
    .map(([name, rooms]) => ({ name, rooms }))
})
function deviceOkRate (d) {
  if (!d.totalCount) return 0
  return Math.round((d.totalCount - d.abnormalCount) / d.totalCount * 100)
}
/** 两场会议实际重叠的那段时间 */
function overlapRange (c) {
  const start = Math.max(parseDate(c.firstStartTime)?.getTime() ?? 0, parseDate(c.secondStartTime)?.getTime() ?? 0)
  const end = Math.min(parseDate(c.firstEndTime)?.getTime() ?? 0, parseDate(c.secondEndTime)?.getTime() ?? 0)
  return `${timeLabel(new Date(start))} - ${timeLabel(new Date(end))}`
}
function upcomingLabel (m) {
  if (m.ongoing) return '进行中'
  if (m.minutesToStart == null) return '待开始'
  if (m.minutesToStart <= 0) return '即将开始'
  if (m.minutesToStart < 60) return `还有 ${m.minutesToStart} 分钟`
  return `还有 ${Math.round(m.minutesToStart / 60)} 小时`
}
function upcomingTagType (m) {
  if (m.ongoing) return 'success'
  if (m.minutesToStart != null && m.minutesToStart <= SOON_MINUTES) return 'warning'
  return 'primary'
}

async function loadOverview () {
  overviewLoading.value = true
  try {
    const [timeline, conflicts, next, devices] = await Promise.all([
      meetingTimelineApi(timelineDate.value),
      meetingConflictPairsApi(timelineDate.value),
      meetingUpcomingApi(),
      meetingDeviceSummaryApi()
    ])
    timelineRooms.value = timeline?.rooms || []
    timelineMeetings.value = timeline?.meetings || []
    conflictPairs.value = conflicts || []
    upcoming.value = next || []
    deviceSummary.value = devices || []
  } catch (error) {
    ElMessage.error(error.message || '总览数据加载失败')
  } finally {
    overviewLoading.value = false
  }
}
function refreshAll () {
  loadOverview()
  loadPage()
  notifStore.refreshLiveMeetings()
}

/* ---------------- 会议抽屉 + AI 纪要（原会议助手能力） ---------------- */
const meetingDrawer = reactive({
  visible: false, loading: false, generating: false,
  data: null, minutes: '', actionItems: [], rawText: ''
})
async function openMeeting (meeting) {
  if (!meeting?.meetingId) return
  meetingDrawer.visible = true
  meetingDrawer.loading = true
  meetingDrawer.data = null
  meetingDrawer.minutes = ''
  meetingDrawer.actionItems = []
  meetingDrawer.rawText = ''
  try {
    const [detail, known] = [
      await meetingDetailApi(meeting.meetingId),
      timelineMeetings.value.find(m => m.meetingId === meeting.meetingId) ||
        upcoming.value.find(m => m.meetingId === meeting.meetingId)
    ]
    meetingDrawer.data = {
      ...known,
      roomName: known?.roomName || '',
      hostName: known?.hostName || '',
      participantCount: known?.participantCount ?? 0,
      startTime: known?.startTime || detail.startTime,
      endTime: known?.endTime || detail.endTime,
      status: detail.status,
      theme: detail.theme
    }
    meetingDrawer.minutes = detail.minutesContent || ''
    // 线上参会归档的转写文本，回写到输入框，可直接在此基础上生成纪要
    meetingDrawer.rawText = detail.transcriptText || ''
    meetingDrawer.actionItems = detail.actionItems || []
  } catch (error) {
    ElMessage.error(error.message || '会议详情加载失败')
  } finally {
    meetingDrawer.loading = false
  }
}
async function generateMinutes () {
  if (!meetingDrawer.data?.meetingId) return
  meetingDrawer.generating = true
  try {
    const res = await meetingGenerateMinutesApi(meetingDrawer.data.meetingId, { rawText: meetingDrawer.rawText })
    meetingDrawer.minutes = res?.minutesContent || ''
    meetingDrawer.actionItems = res?.actionItems || []
    ElMessage.success('AI 纪要已生成')
    loadOverview()
  } catch (error) {
    ElMessage.error(error.message || 'AI 生成纪要失败')
  } finally {
    meetingDrawer.generating = false
  }
}

/* ---------------- 预定会议 ---------------- */
const userOptions = ref([])
const booking = reactive({
  visible: false, loading: false,
  theme: '', roomId: null, timeRange: null,
  hostUserId: null, participantIds: [], conflicts: []
})

async function loadUsers () {
  try {
    // 免权限的轻量接口：/user/page 需要 system:user:read，普通账号调不了
    userOptions.value = await userOptionsApi() || []
  } catch { /* 下拉为空不影响主流程，后端仍会校验 */ }
}

function pad (n) { return String(n).padStart(2, '0') }
function fmtDateTime (d) {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:00:00`
}

async function openBooking () {
  booking.theme = ''
  // 默认下一个整点开始、时长 1 小时；已过 17 点则顺延到明天 9 点
  const start = new Date()
  start.setMinutes(0, 0, 0)
  start.setHours(start.getHours() + 1)
  if (start.getHours() >= 18) { start.setDate(start.getDate() + 1); start.setHours(9) }
  const end = new Date(start.getTime() + 3600000)
  booking.timeRange = [fmtDateTime(start), fmtDateTime(end)]
  booking.hostUserId = userStore.userInfo?.userId || null
  booking.participantIds = []
  booking.conflicts = []
  booking.visible = true
  if (!userOptions.value.length) await loadUsers()
}

async function submitBooking () {
  if (!booking.theme || !booking.hostUserId
    || !booking.timeRange || booking.timeRange.length !== 2) {
    ElMessage.warning('请完整填写主题、时间与主持人')
    return
  }
  booking.loading = true
  try {
    // 不带 roomId + meetingMode=ONLINE → 后端判定为线上会议：免审批、自动生成会议号
    const created = await meetingCreateApi({
      theme: booking.theme,
      meetingMode: 'ONLINE',
      startTime: booking.timeRange[0],
      endTime: booking.timeRange[1],
      hostUserId: booking.hostUserId,
      participantIds: booking.participantIds
    })
    booking.visible = false
    await loadOverview()
    if (activeTab.value === 'online') await loadOnline()
    notifStore.refreshLiveMeetings()
    const no = created?.meetingNo
    ElMessageBox.alert(
      no ? `会议号：${no}\n发给参会人即可用这个号加入，会议详情里也能查到。`
          : '预约成功，会议号已生成，可在会议详情里查看。',
      '线上会议预约成功',
      { confirmButtonText: no ? '复制会议号' : '好的', type: 'success' }
    ).then(() => { if (no) copyText(no) }).catch(() => { /* 关闭弹窗 */ })
  } catch (error) {
    ElMessage.error(error?.message || '预约失败')
  } finally {
    booking.loading = false
  }
}

function copyText (text) {
  if (!text) return
  navigator.clipboard?.writeText(text)
    .then(() => ElMessage.success('已复制：' + text))
    .catch(() => ElMessage.info(text))
}

/* ---------------- 录音 / 上传录音 → 转写 → 填进纪要原文 ---------------- */
const asr = reactive({ recording: false, seconds: 0, transcribing: false, hint: '' })
const audioFileRef = ref(null)
let recorder = null
let asrTimer = null

function pickAudioFile () { audioFileRef.value?.click() }

async function onAudioFile (event) {
  const file = event.target.files?.[0]
  event.target.value = ''          // 允许重复选同一个文件
  if (file) await runTranscribe(file)
}

async function toggleRecord () {
  if (asr.recording) { await stopRecord(); return }
  const blockReason = voiceBlockReason()
  if (blockReason) {
    ElMessage.warning({ message: blockReason, duration: 6000 })
    return
  }
  try {
    recorder = createRecorder()
    await recorder.start()
    asr.recording = true
    asr.seconds = 0
    asrTimer = setInterval(() => { asr.seconds++ }, 1000)
    ElMessage.info('开始录音，再次点击结束')
  } catch (error) {
    recorder = null
    ElMessage.warning(describeMicError(error))
  }
}

async function stopRecord () {
  clearInterval(asrTimer)
  asrTimer = null
  asr.recording = false
  const blob = await recorder?.stop()
  recorder = null
  if (blob) await runTranscribe(blob)
}

async function runTranscribe (blob) {
  asr.transcribing = true
  asr.hint = '正在转码音频…'
  try {
    const { text, seconds, chunks } = await transcribeAudio(blob, (done, total) => {
      asr.hint = total > 1
        ? `正在转写第 ${done}/${total} 段…（长录音会自动分片，请耐心等待）`
        : '正在转写…'
    })
    if (!text) { ElMessage.warning('未识别出内容，请重试'); return }
    meetingDrawer.rawText = meetingDrawer.rawText ? meetingDrawer.rawText + '\n' + text : text
    ElMessage.success(`转写完成：${seconds.toFixed(1)} 秒${chunks > 1 ? `，分 ${chunks} 段` : ''}`)
  } catch (error) {
    const message = error?.message || ''
    // 1210 = 智谱静音检测没找到人声片段，原始报错用户看不懂
    ElMessage.error(message.includes('1210') || message.includes('no audio segment')
      ? '没有检测到人声，请靠近麦克风、放慢语速再说一次'
      : (message || '转写失败'))
  } finally {
    asr.transcribing = false
    asr.hint = ''
  }
}

onBeforeUnmount(() => {
  clearInterval(asrTimer)
  recorder?.cancel()
})

function viewRoomTimeline (row) {
  activeTab.value = 'overview'
  timelineDate.value = todayStr
  focusedRoomId.value = row.roomId
  loadOverview().then(() => {
    nextTick(() => {
      document.querySelector('.gantt-row.focused')?.scrollIntoView({ block: 'center', behavior: 'smooth' })
    })
  })
  setTimeout(() => { focusedRoomId.value = null }, 6000)
}

/* ---------------- 会议室档案 ---------------- */
const rows = ref([])
const selected = ref([])
const total = ref(0)
const loading = ref(false)
const filters = reactive({ roomName: '', roomType: '', availableStatus: '' })
const page = reactive({ current: 1, size: 20 })

const dialog = reactive({ visible: false, mode: 'create', loading: false, targetId: null })
const formRef = ref()
const DEVICE_ROW = () => ({ deviceType: '', totalCount: 1, abnormalCount: 0, remark: '' })
const emptyForm = () => ({
  roomName: '',
  roomCode: '',
  capacity: 10,
  roomType: '内部会议室',
  location: '',
  floorNo: '',
  managerName: '',
  contactPhone: '',
  availableStatus: 'NORMAL',
  allowBooking: true,
  needApproval: false,
  imageUrl: '',
  remark: '',
  deviceRows: []
})
const form = reactive(emptyForm())

const rules = {
  roomName: [{ required: true, message: '请输入会议室名称', trigger: 'blur' }],
  roomCode: [{ required: true, message: '请输入会议室编码', trigger: 'blur' }],
  capacity: [{ required: true, message: '请输入坐席数', trigger: 'blur' }],
  roomType: [{ required: true, message: '请选择会议室类型', trigger: 'change' }]
}

async function loadPage () {
  loading.value = true
  try {
    const data = await meetingRoomPageApi({ ...filters, current: page.current, size: page.size })
    rows.value = data.records || []
    total.value = data.total || 0
  } finally {
    loading.value = false
  }
}
function resetFilters () {
  Object.assign(filters, { roomName: '', roomType: '', availableStatus: '' })
  page.current = 1
  loadPage()
}
function openCreate () {
  Object.assign(form, emptyForm())
  dialog.targetId = null
  dialog.mode = 'create'
  dialog.visible = true
}
async function openEdit (row) {
  Object.assign(form, {
    roomName: row.roomName,
    roomCode: row.roomCode,
    capacity: row.capacity,
    roomType: row.roomType,
    location: row.location || '',
    floorNo: row.floorNo || '',
    managerName: row.managerName || '',
    contactPhone: row.contactPhone || '',
    availableStatus: row.availableStatus,
    allowBooking: !!row.allowBooking,
    needApproval: !!row.needApproval,
    imageUrl: row.imageUrl || '',
    remark: row.remark || '',
    deviceRows: []
  })
  dialog.targetId = row.roomId
  dialog.mode = 'edit'
  dialog.visible = true
  try {
    const devices = await meetingRoomDevicesApi(row.roomId) || []
    form.deviceRows = devices.map(d => ({
      deviceType: d.deviceType,
      totalCount: d.totalCount ?? 1,
      abnormalCount: d.abnormalCount ?? 0,
      remark: d.remark || ''
    }))
  } catch (e) {
    // 台账没数据时用逗号分隔的设备清单兜底
    form.deviceRows = deviceTags(row.devices).map(name => ({ deviceType: name, totalCount: 1, abnormalCount: 0, remark: '' }))
  }
}
function addDeviceRow () {
  form.deviceRows.push(DEVICE_ROW())
}
async function submitForm () {
  if (!(await formRef.value?.validate().catch(() => false))) return
  dialog.loading = true
  try {
    // 设备台账是唯一真源，逗号清单由它派生，保证流程下拉与展示不丢
    const deviceRows = form.deviceRows.filter(d => d.deviceType)
    const payload = {
      roomName: form.roomName,
      roomCode: form.roomCode,
      capacity: form.capacity,
      roomType: form.roomType,
      location: form.location,
      floorNo: form.floorNo,
      managerName: form.managerName,
      contactPhone: form.contactPhone,
      availableStatus: form.availableStatus,
      devices: [...new Set(deviceRows.map(d => d.deviceType))],
      allowBooking: form.allowBooking,
      needApproval: form.needApproval,
      imageUrl: form.imageUrl,
      remark: form.remark
    }
    const saved = dialog.mode === 'create'
      ? await meetingRoomCreateApi(payload)
      : await meetingRoomUpdateApi(dialog.targetId, payload)
    ElMessage.success(dialog.mode === 'create' ? '新增成功' : '保存成功')
    const roomId = saved?.roomId || dialog.targetId
    if (roomId) await meetingRoomDevicesSaveApi(roomId, deviceRows)
    dialog.visible = false
    await Promise.all([loadPage(), loadOverview()])
  } catch (error) {
    ElMessage.error(error.message || '保存失败')
  } finally {
    dialog.loading = false
  }
}
async function remove (row) {
  try {
    await ElMessageBox.confirm(`确认删除「${row.roomName}」吗？`, '提示', { type: 'warning' })
    await meetingRoomDeleteApi(row.roomId)
    ElMessage.success('删除成功')
    await Promise.all([loadPage(), loadOverview()])
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '删除失败')
  }
}
async function batchDelete () {
  try {
    await ElMessageBox.confirm(`确认删除选中的 ${selected.value.length} 项吗？`, '提示', { type: 'warning' })
    await meetingRoomBatchDeleteApi(selected.value.map(r => r.roomId))
    selected.value = []
    ElMessage.success('删除成功')
    await Promise.all([loadPage(), loadOverview()])
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '删除失败')
  }
}
async function exportFile () {
  try {
    await meetingRoomExportApi({ ...filters })
    ElMessage.success('导出成功')
  } catch (e) {
    ElMessage.error(e.message || '导出失败')
  }
}
function deviceTags (devices) {
  if (!devices) return []
  if (Array.isArray(devices)) return devices
  return String(devices).split(',').map(d => d.trim()).filter(Boolean)
}
async function uploadImage (options) {
  try {
    const res = await fileUploadApi(options.file, { userId: userStore.userInfo?.userId }, percent => options.onProgress?.({ percent }))
    form.imageUrl = res?.fileUrl || res?.url || res?.data?.fileUrl || res?.data?.url || res?.data || ''
    ElMessage.success('上传成功')
    options.onSuccess?.()
  } catch (error) {
    ElMessage.error(error.message || '上传失败')
    options.onError?.(error)
  }
}
function fullscreen () {
  document.querySelector('.meeting-page')?.requestFullscreen?.()
}

onMounted(async () => {
  notifStore.refreshLiveMeetings()
  await Promise.all([loadOverview(), loadPage()])
  tickTimer = setInterval(() => {
    nowTick.value = Date.now()
    // 线上会议状态按时间自动流转（已预约 → 进行中 → 已结束），页签激活时每 30 秒刷新
    if (activeTab.value === 'online') loadOnline()
  }, 30000)
})
onBeforeUnmount(() => clearInterval(tickTimer))
</script>

<style scoped>
/* 页面不自己铺底色，交给 layout 的 --oa-app-background / --oa-bg：
   深色、午夜、玻璃主题下自铺 #f5f7fa 会露出一块发亮的浅底 */
.meeting-page { min-height: 100%; }
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.page-header h2 { margin: 0; color: var(--oa-text); font-size: 20px; }
.page-header p { margin: 6px 0 0; color: var(--oa-muted); font-size: 13px; }
.header-actions { display: flex; gap: 8px; }
/* 卡片底 / 边框 / 阴影一律走主题变量，四套主题自动跟随 */
.card-box { background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 6px; box-shadow: 0 2px 8px var(--oa-shadow); }
.meeting-tabs :deep(.el-tabs__content) { padding-top: 12px; }
/* 页签角标：直接沿用 Element Plus 默认徽标，与邮件角标的形状、配色完全一致 */
.meeting-tab-badge { margin-left: 6px; vertical-align: middle; }
.card-head { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; }
.card-head h3 { margin: 0; font-size: 15px; color: var(--oa-text); }
.card-sub { color: var(--oa-muted); font-size: 12px; letter-spacing: .4px; }
.head-legend { margin-left: auto; display: flex; align-items: center; gap: 6px; font-size: 12px; color: var(--oa-muted); }
.head-legend .lg { width: 10px; height: 10px; border-radius: 2px; display: inline-block; margin-left: 8px; }
/* 图例与状态色是数据语义色（已结束 / 进行中 / 未开始 / 含纪要），四套主题下保持同一含义，不跟随主题主色 */
.lg-done { background: color-mix(in srgb, var(--oa-muted) 55%, transparent); }
.lg-ongoing { background: #22c55e; }
.lg-upcoming { background: #3b82f6; }
.lg-minutes { background: #a855f7; }
.empty-hint { padding: 28px 0; text-align: center; color: var(--oa-muted); font-size: 13px; }

/* 工具条 */
.overview-toolbar { display: flex; align-items: center; gap: 12px; padding: 12px 14px; margin-bottom: 14px; }
.stat-text { margin-left: auto; color: var(--oa-muted); font-size: 13px; }
.stat-text b { color: var(--oa-text); }
.stat-text .warn { color: #ef4444; font-style: normal; }

/* 甘特图 */
.gantt-card { padding: 14px 16px 16px; margin-bottom: 14px; }
.gantt { --room-col: 190px; }
.gantt-axis, .gantt-row { display: flex; align-items: center; }
.gantt-axis {
  position: relative; z-index: 2;
  height: 30px; border-bottom: 1px solid var(--oa-border);
}
.gantt-room-cell { flex: 0 0 var(--room-col); width: var(--room-col); padding-right: 12px; }
.gantt-room-cell .room-name { display: block; font-size: 13px; color: var(--oa-text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.room-meta { display: flex; gap: 4px; margin-top: 2px; }
.gantt-scale, .gantt-track { position: relative; flex: 1 1 auto; min-width: 0; }
.scale-tick {
  position: absolute; top: 0; transform: translateX(-50%);
  font-size: 11px; color: var(--oa-muted); white-space: nowrap;
}
/* 首尾刻度改为内对齐：8:00 不再伸进房间列，18:00 不再被卡片右缘裁掉 */
.scale-tick:first-child { transform: none; }
.scale-tick:last-child { transform: translateX(-100%); }
.gantt-row { height: 54px; border-bottom: 1px dashed var(--oa-border); }
.gantt-row.focused { background: color-mix(in srgb, var(--oa-warning) 16%, transparent); }
.gantt-track { height: 100%; background: var(--oa-surface-muted); border-radius: 4px; overflow: hidden; }
.gantt-grid { position: absolute; top: 0; bottom: 0; width: 1px; background: var(--oa-border); }
.gantt-now { position: absolute; top: 0; bottom: 0; width: 2px; background: #ef4444; box-shadow: 0 0 6px rgba(239,68,68,.6); z-index: 3; }
.gantt-block {
  position: absolute; top: 11px; height: 32px; border-radius: 4px; z-index: 2; cursor: pointer;
  display: flex; align-items: center; padding: 0 6px; overflow: hidden; font-size: 12px; color: #fff;
  transition: transform .15s, box-shadow .15s;
}
.gantt-block:hover { transform: translateY(-1px); box-shadow: 0 4px 12px var(--oa-shadow); z-index: 4; }
.block-text { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
/* 已结束用中性灰的半透明块：浅色主题下是浅灰配深字，深色主题下是暗灰配亮字，两边都读得清 */
.gantt-block.done {
  background: linear-gradient(135deg, color-mix(in srgb, var(--oa-muted) 48%, transparent), color-mix(in srgb, var(--oa-muted) 30%, transparent));
  color: var(--oa-text);
}
.gantt-block.ongoing { background: linear-gradient(135deg, #16a34a, #22c55e); }
.gantt-block.upcoming { background: linear-gradient(135deg, #2563eb, #3b82f6); }
.minutes-dot { flex: 0 0 auto; margin-left: auto; width: 6px; height: 6px; border-radius: 50%; background: #fff; box-shadow: 0 0 0 2px rgba(168,85,247,.9); }

/* 下半区两列 */
.grid-half { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.grid-half > .card-box { padding: 14px 16px 16px; }

/* 楼层使用情况 */
.floor-stats { display: flex; flex-wrap: wrap; gap: 14px; margin-bottom: 14px; font-size: 12px; color: var(--oa-muted); }
.floor-stats b { color: var(--oa-text); margin-left: 4px; }
.floor-stats .dot { display: inline-block; width: 8px; height: 8px; border-radius: 2px; margin-right: 5px; }
.dot-free { background: #22c55e; }
.dot-busy { background: #ec4899; }
.dot-soon { background: #3b82f6; }
.dot-mt { background: #f59e0b; }
.floors { display: flex; flex-direction: column; }
.floor-row {
  display: flex; align-items: center; gap: 16px;
  padding: 6px 0; border-bottom: 1px dashed var(--oa-border);
}
.floor-row:first-child { padding-top: 0; }
.floor-row:last-child { border-bottom: none; padding-bottom: 0; }
.floor-tag-col { flex: none; display: flex; flex-direction: column; align-items: center; gap: 4px; min-width: 56px; }
.floor-tag { font-size: 12px; font-weight: 700; color: var(--oa-text); padding: 2px 9px; border-radius: 4px; background: var(--oa-primary-soft); }
.floor-rooms { font-size: 11px; color: var(--oa-muted); }

/* ── 3D 楼层：地板平面 rotateX(60) rotateZ(-45) 做等距视角，
     房间在此平面上沿 +Z 挤出高度，顶面 + 两个受光侧面构成体块 ── */
.iso-scene {
  flex: 1; min-width: 0; position: relative;
  height: calc(112px + var(--rows, 1) * 36px);
  perspective: 900px; perspective-origin: 50% 45%;
  display: flex; align-items: center; justify-content: center;
}
.iso-plate {
  position: relative;
  display: grid; grid-template-columns: repeat(3, 64px);
  gap: 16px; padding: 12px; border-radius: 10px;
  border: 1px solid var(--oa-border);
  background-color: color-mix(in srgb, var(--oa-primary) 10%, var(--oa-surface-muted));
  background-image:
    repeating-linear-gradient(0deg, transparent 0 79px, color-mix(in srgb, var(--oa-primary) 22%, transparent) 79px 80px),
    repeating-linear-gradient(90deg, transparent 0 79px, color-mix(in srgb, var(--oa-primary) 22%, transparent) 79px 80px);
  transform-style: preserve-3d;
  transform: rotateX(60deg) rotateZ(-45deg);
}
.iso-tile {
  position: relative; width: 64px; height: 64px; padding: 0; border: none; background: none;
  transform-style: preserve-3d; cursor: pointer;
  transition: transform .25s ease;
}
.iso-tile:hover { transform: translateZ(10px); }
.iso-tile .cube { position: absolute; inset: 0; transform-style: preserve-3d; }
.iso-tile .face { position: absolute; display: block; }
/* 状态色：顶面最亮，南侧面中灰，西侧面最暗，形成体积感 */
.st-free { --c: #22c55e; }
.st-busy { --c: #ec4899; }
.st-soon { --c: #3b82f6; }
.st-mt { --c: #f59e0b; }
.face-top {
  inset: 0; border-radius: 6px; transform: translateZ(var(--h, 9px));
  background: linear-gradient(135deg, color-mix(in srgb, var(--c) 82%, #ffffff 18%), var(--c));
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, .38);
}
.face-south {
  left: 0; top: 100%; width: 100%; height: var(--h, 9px);
  transform-origin: top; transform: rotateX(90deg);
  background: color-mix(in srgb, var(--c) 70%, #000000 30%);
}
.face-west {
  top: 0; left: 0; width: var(--h, 9px); height: 100%;
  transform-origin: left; transform: rotateY(-90deg);
  background: color-mix(in srgb, var(--c) 50%, #000000 50%);
}
/* 房间名做成正对镜头的"广告牌"：抬到楼顶上方后做父变换的逆变换 */
.iso-label {
  position: absolute; left: 50%; top: 50%; pointer-events: none;
  transform: translate(-50%, -50%) translateZ(calc(var(--h, 9px) + 16px)) rotateZ(45deg) rotateX(-60deg);
  padding: 1px 6px; border-radius: 4px; white-space: nowrap;
  font-size: 10.5px; font-weight: 600; color: var(--oa-text);
  background: color-mix(in srgb, var(--oa-surface) 84%, transparent);
  border: 1px solid var(--oa-border);
}
.iso-tile:hover .iso-label { background: var(--oa-primary); color: #fff; border-color: var(--oa-primary); }

/* 设备就绪状态 */
.device-list { margin: 0; padding: 0; list-style: none; display: flex; flex-direction: column; gap: 12px; }
.device-top { display: flex; justify-content: space-between; align-items: center; font-size: 13px; }
.device-name { color: var(--oa-text); font-weight: 600; }
.device-count { color: #22c55e; font-size: 12px; }
.device-count.abnormal { color: #ef4444; }
.device-bar { height: 6px; margin: 6px 0; border-radius: 3px; background: var(--oa-border); overflow: hidden; }
.device-bar i { display: block; height: 100%; border-radius: 3px; background: linear-gradient(90deg, #34d399, #22c55e); transition: width .5s ease; }
.device-foot { display: flex; align-items: center; justify-content: space-between; font-size: 12px; color: var(--oa-muted); }

/* 冲突提醒：红色系底用半透明 danger 混出来，浅底/深底都成立 */
.conflict-list-card { margin: 0; padding: 0; list-style: none; display: flex; flex-direction: column; gap: 12px; }
.conflict-list-card li {
  padding: 10px 12px; border-radius: 6px;
  border: 1px solid color-mix(in srgb, #ef4444 38%, transparent);
  border-left: 3px solid #ef4444;
  background: color-mix(in srgb, #ef4444 10%, transparent);
}
.conflict-head { display: flex; justify-content: space-between; margin-bottom: 6px; }
.conflict-room { font-size: 13px; font-weight: 600; color: var(--oa-text); }
.conflict-time { font-size: 12px; color: #ef4444; }
.conflict-pair { display: flex; align-items: center; gap: 8px; font-size: 12px; color: var(--oa-muted); flex-wrap: wrap; }
.conflict-item { cursor: pointer; text-decoration: underline dotted #f0a4a4; }
.conflict-item:hover { color: var(--oa-primary); }
.conflict-vs { padding: 0 6px; border-radius: 3px; background: #ef4444; color: #fff; font-size: 11px; }

/* 即将开始 */
.upcoming-list { margin: 0; padding: 0; list-style: none; display: flex; flex-direction: column; gap: 10px; }
.upcoming-list li { display: flex; align-items: center; gap: 12px; padding: 8px 10px; border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface-muted); }
.up-time { flex: 0 0 auto; font-size: 12px; color: var(--oa-muted); font-variant-numeric: tabular-nums; }
.up-main { flex: 1 1 auto; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.up-theme { font-size: 13px; color: var(--oa-text); cursor: pointer; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.up-theme:hover { color: var(--oa-primary); }
.up-meta { font-size: 11px; color: var(--oa-muted); }

/* 档案列表 */
.filter-panel { padding: 15px 16px 2px; margin-bottom: 14px; }
.filter-panel :deep(.el-form-item) { margin-bottom: 13px; }
.filter-panel :deep(.el-input), .filter-panel :deep(.el-select) { width: 180px; }
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; padding: 10px 12px; }
.toolbar-left { display: flex; align-items: center; gap: 8px; }
.result-count { color: var(--oa-muted); font-size: 13px; }
.table-panel { padding: 0 12px 12px; }
.table-panel :deep(.el-table) { border-left: 0; border-right: 0; }
.table-panel :deep(.el-table th.el-table__cell) { background: var(--oa-surface-muted); color: var(--oa-muted); }
.table-panel :deep(.el-table td.el-table__cell) { color: var(--oa-text); }
.no-image { color: var(--oa-muted); font-size: 12px; }
.pagination { display: flex; justify-content: flex-end; padding-top: 12px; }
.device-editor { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.device-row { display: flex; align-items: center; gap: 8px; }
.device-field { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: var(--oa-muted); }
.room-image-uploader :deep(.el-upload) { border: 1px dashed var(--oa-border); background: var(--oa-surface-muted); border-radius: 6px; cursor: pointer; position: relative; overflow: hidden; transition: .2s; }
.room-image-uploader :deep(.el-upload:hover) { border-color: var(--oa-primary); }
.room-preview { width: 120px; height: 80px; object-fit: cover; display: block; }
.upload-placeholder { width: 120px; height: 80px; display: flex; flex-direction: column; align-items: center; justify-content: center; color: var(--oa-muted); }
.upload-placeholder span { font-size: 12px; margin-top: 4px; }

/* 会议抽屉 */
.meeting-detail p { margin: 0 0 10px; display: flex; align-items: center; gap: 10px; font-size: 13px; color: var(--oa-text); }
.meeting-detail span { flex: 0 0 62px; color: var(--oa-muted); font-size: 12px; }
.minutes-actions { display: flex; flex-wrap: wrap; gap: 8px; margin: 10px 0; }
.meeting-no { font-family: Consolas, Monaco, monospace; font-weight: 600; letter-spacing: .5px; }
.asr-hint { margin: 0 0 8px; font-size: 12px; color: var(--oa-muted); }
.booking-conflict p { margin: 2px 0; font-size: 12px; }
.minutes-content { white-space: pre-wrap; padding: 12px; border-radius: 6px; background: var(--oa-surface-muted); border: 1px solid var(--oa-border); font-size: 12px; line-height: 1.7; color: var(--oa-text); }
.action-items { margin: 0; padding-left: 18px; font-size: 12px; color: var(--oa-muted); }
.action-items li { margin-bottom: 4px; }
</style>
