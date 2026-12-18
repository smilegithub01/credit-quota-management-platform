<template>
  <el-config-provider :locale="zhCn">
    <div id="app">
      <!-- 登录页：裸页，不带导航 -->
      <router-view v-if="isLoginPage" />

      <!-- 业务页：侧边栏 + 顶栏 + 内容区 -->
      <el-container v-else class="layout">
        <!-- 桌面侧栏 -->
        <el-aside v-if="!isMobile" :width="collapsed ? '64px' : '232px'" class="sidebar">
          <div class="sidebar-logo" :class="{ 'is-collapsed': collapsed }">
            <span class="logo-mark">信</span>
            <span v-if="!collapsed" class="logo-text">
              <b>信贷额度管控</b>
              <small>CREDIT QUOTA CONTROL</small>
            </span>
          </div>
          <el-menu
            :default-active="activeMenu"
            :collapse="collapsed"
            :collapse-transition="false"
            background-color="transparent"
            text-color="#b9c7d8"
            active-text-color="#ffffff"
            router
          >
            <el-menu-item index="/dashboard">
              <el-icon><Odometer /></el-icon><template #title>工作台</template>
            </el-menu-item>
            <el-menu-item index="/quota">
              <el-icon><Coin /></el-icon><template #title>额度管理</template>
            </el-menu-item>
            <el-menu-item index="/quota/product-config">
              <el-icon><Setting /></el-icon><template #title>产品额度配置</template>
            </el-menu-item>
            <el-menu-item index="/query">
              <el-icon><DataAnalysis /></el-icon><template #title>多维查询视图</template>
            </el-menu-item>
            <el-menu-item index="/preflight">
              <el-icon><Aim /></el-icon><template #title>业务前预检试算</template>
            </el-menu-item>
            <el-menu-item index="/customer">
              <el-icon><User /></el-icon><template #title>客户管理</template>
            </el-menu-item>
            <el-menu-item index="/approval">
              <el-icon><DocumentChecked /></el-icon>
              <template #title>
                审批流程
                <span v-if="pendingApprovals" class="menu-badge">{{ pendingApprovals }}</span>
              </template>
            </el-menu-item>

            <div class="menu-section" v-if="!collapsed"><span>贷后管理</span></div>
            <el-menu-item index="/postloan/collateral">
              <el-icon><Files /></el-icon><template #title>押品台账</template>
            </el-menu-item>
            <el-menu-item index="/postloan/inspection">
              <el-icon><Notebook /></el-icon><template #title>贷后检查</template>
            </el-menu-item>
            <el-menu-item index="/postloan/classification">
              <el-icon><Histogram /></el-icon><template #title>五级分类</template>
            </el-menu-item>
            <el-menu-item index="/postloan/overdue">
              <el-icon><AlarmClock /></el-icon><template #title>逾期催收</template>
            </el-menu-item>
            <el-menu-item index="/postloan/review">
              <el-icon><Stamp /></el-icon><template #title>额度年审</template>
            </el-menu-item>

            <div class="menu-section" v-if="!collapsed"><span>报表中心</span></div>
            <el-menu-item index="/demo">
              <el-icon><DataBoard /></el-icon><template #title>演示数据</template>
            </el-menu-item>

            <div class="menu-section" v-if="!collapsed"><span>风险监控</span></div>
            <el-menu-item index="/risk/monitor">
              <el-icon><Monitor /></el-icon><template #title>风险监控</template>
            </el-menu-item>
            <el-menu-item index="/risk/warning">
              <el-icon><Warning /></el-icon>
              <template #title>
                风险预警
                <span v-if="unhandledWarnings" class="menu-badge menu-badge--danger">{{ unhandledWarnings }}</span>
              </template>
            </el-menu-item>
            <el-menu-item index="/risk">
              <el-icon><DataAnalysis /></el-icon><template #title>风险总览</template>
            </el-menu-item>

            <template v-if="isAdmin">
              <div class="menu-section" v-if="!collapsed"><span>系统</span></div>
              <el-menu-item index="/system/user"><el-icon><UserFilled /></el-icon><template #title>用户管理</template></el-menu-item>
              <el-menu-item index="/system/role"><el-icon><Key /></el-icon><template #title>角色管理</template></el-menu-item>
              <el-menu-item index="/system/config"><el-icon><Setting /></el-icon><template #title>系统配置</template></el-menu-item>
              <el-menu-item index="/system/logs"><el-icon><Tickets /></el-icon><template #title>操作日志</template></el-menu-item>
            </template>
          </el-menu>

          <div class="sidebar-foot" v-if="!collapsed">
            <span class="status-dot"></span> 系统运行正常
            <span class="version">v2.0</span>
          </div>
        </el-aside>

        <!-- 手机端抽屉 -->
        <el-drawer v-model="drawerVisible" direction="ltr" size="268px" :with-header="false" class="mobile-drawer">
          <div class="sidebar-logo">
            <span class="logo-mark">信</span>
            <span class="logo-text"><b>信贷额度管控</b><small>CREDIT QUOTA CONTROL</small></span>
          </div>
          <el-menu :default-active="activeMenu" background-color="transparent" text-color="#b9c7d8"
            active-text-color="#ffffff" router @select="drawerVisible = false">
            <el-menu-item index="/dashboard"><el-icon><Odometer /></el-icon><template #title>工作台</template></el-menu-item>
            <el-menu-item index="/quota"><el-icon><Coin /></el-icon><template #title>额度管理</template></el-menu-item>
            <el-menu-item index="/quota/product-config"><el-icon><Setting /></el-icon><template #title>产品额度配置</template></el-menu-item>
            <el-menu-item index="/query"><el-icon><DataAnalysis /></el-icon><template #title>多维查询视图</template></el-menu-item>
            <el-menu-item index="/preflight"><el-icon><Aim /></el-icon><template #title>业务前预检试算</template></el-menu-item>
            <el-menu-item index="/customer"><el-icon><User /></el-icon><template #title>客户管理</template></el-menu-item>
            <el-menu-item index="/approval">
              <el-icon><DocumentChecked /></el-icon>
              <template #title>审批流程<span v-if="pendingApprovals" class="menu-badge">{{ pendingApprovals }}</span></template>
            </el-menu-item>
            <div class="menu-section"><span>贷后管理</span></div>
            <el-menu-item index="/postloan/collateral"><el-icon><Files /></el-icon><template #title>押品台账</template></el-menu-item>
            <el-menu-item index="/postloan/inspection"><el-icon><Notebook /></el-icon><template #title>贷后检查</template></el-menu-item>
            <el-menu-item index="/postloan/classification"><el-icon><Histogram /></el-icon><template #title>五级分类</template></el-menu-item>
            <el-menu-item index="/postloan/overdue"><el-icon><AlarmClock /></el-icon><template #title>逾期催收</template></el-menu-item>
            <el-menu-item index="/postloan/review"><el-icon><Stamp /></el-icon><template #title>额度年审</template></el-menu-item>
            <div class="menu-section"><span>报表中心</span></div>
            <el-menu-item index="/demo"><el-icon><DataBoard /></el-icon><template #title>演示数据</template></el-menu-item>
            <div class="menu-section"><span>风险监控</span></div>
            <el-menu-item index="/risk/monitor"><el-icon><Monitor /></el-icon><template #title>风险监控</template></el-menu-item>
            <el-menu-item index="/risk/warning">
              <el-icon><Warning /></el-icon>
              <template #title>风险预警<span v-if="unhandledWarnings" class="menu-badge menu-badge--danger">{{ unhandledWarnings }}</span></template>
            </el-menu-item>
            <el-menu-item index="/risk"><el-icon><DataAnalysis /></el-icon><template #title>风险总览</template></el-menu-item>
            <template v-if="isAdmin">
              <div class="menu-section"><span>系统</span></div>
              <el-menu-item index="/system/user"><el-icon><UserFilled /></el-icon><template #title>用户管理</template></el-menu-item>
              <el-menu-item index="/system/role"><el-icon><Key /></el-icon><template #title>角色管理</template></el-menu-item>
              <el-menu-item index="/system/config"><el-icon><Setting /></el-icon><template #title>系统配置</template></el-menu-item>
              <el-menu-item index="/system/logs"><el-icon><Tickets /></el-icon><template #title>操作日志</template></el-menu-item>
            </template>
          </el-menu>
        </el-drawer>

        <el-container class="main">
          <el-header class="topbar">
            <div class="topbar-left">
              <button class="icon-btn" @click="onMenuButton" :aria-label="isMobile ? '打开菜单' : '折叠菜单'">
                <el-icon><Fold v-if="!collapsed && !isMobile" /><Expand v-else-if="!isMobile" /><Menu v-else /></el-icon>
              </button>
              <div class="topbar-divider"></div>
              <div class="crumbs">
                <span class="crumbs-root">管控平台</span>
                <el-icon class="crumbs-arrow"><Right /></el-icon>
                <span class="crumbs-current">{{ pageTitle }}</span>
              </div>
            </div>
            <div class="topbar-right">
              <el-tooltip content="风险预警" placement="bottom">
                <button class="icon-btn notify" @click="$router.push('/risk/warning')" aria-label="风险预警">
                  <el-icon><Bell /></el-icon>
                  <span v-if="unhandledWarnings" class="notify-dot"></span>
                </button>
              </el-tooltip>
              <div class="topbar-divider"></div>
              <el-dropdown @command="handleCommand" trigger="click">
                <span class="user-chip">
                  <el-avatar :size="30" class="user-avatar">{{ userInitial }}</el-avatar>
                  <span class="user-meta">
                    <b>{{ username }}</b>
                    <small>{{ isAdmin ? '系统管理员' : '业务专员' }}</small>
                  </span>
                  <el-icon class="user-caret"><ArrowDown /></el-icon>
                </span>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="logout">
                      <el-icon><SwitchButton /></el-icon>退出登录
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </el-header>
          <el-main class="content">
            <router-view />
          </el-main>
        </el-container>
      </el-container>
    </div>
  </el-config-provider>
</template>

<script>
import { ref, computed, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useStore } from 'vuex'
import { ElMessage } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { getDashboardSummary } from '@/api/dashboard'

const TITLES = {
  '/dashboard': '工作台',
  '/quota': '额度管理',
  '/quota/product-config': '产品额度配置',
  '/query': '多维查询视图',
  '/preflight': '业务前预检试算',
  '/customer': '客户管理',
  '/risk': '风险总览',
  '/risk/monitor': '风险监控',
  '/risk/warning': '风险预警',
  '/approval': '审批流程',
  '/postloan/collateral': '押品台账',
  '/postloan/inspection': '贷后检查',
  '/postloan/classification': '五级分类',
  '/postloan/overdue': '逾期催收',
  '/postloan/review': '额度年审',
  '/demo': '演示数据',
  '/system/user': '用户管理',
  '/system/role': '角色管理',
  '/system/config': '系统配置',
  '/system/logs': '操作日志'
}

export default {
  name: 'App',
  setup() {
    const route = useRoute()
    const router = useRouter()
    const store = useStore()
    const collapsed = ref(false)
    const drawerVisible = ref(false)
    const isMobile = ref(false)
    const pendingApprovals = ref(0)
    const unhandledWarnings = ref(0)
    let mediaQuery = null

    const updateIsMobile = () => {
      isMobile.value = mediaQuery ? mediaQuery.matches : window.innerWidth < 768
      if (isMobile.value) collapsed.value = false
    }

    const loadBadges = async () => {
      // 未登录（含登录页）不发请求，避免无效 401 触发跨域噪声
      if (!localStorage.getItem('token')) return
      try {
        const res = await getDashboardSummary()
        const data = res.data || {}
        pendingApprovals.value = Number(data.pendingApprovals || 0)
        unhandledWarnings.value = Number(data.unhandledWarnings || 0)
      } catch (e) { /* 角标非关键，失败静默 */ }
    }

    onMounted(() => {
      mediaQuery = window.matchMedia('(max-width: 767px)')
      updateIsMobile()
      if (mediaQuery.addEventListener) mediaQuery.addEventListener('change', updateIsMobile)
      else mediaQuery.addListener(updateIsMobile)
      if (localStorage.getItem('token') && (!store.state.user.roles || store.state.user.roles.length === 0)) {
        store.dispatch('fetchCurrentUser')
      }
      loadBadges()
    })
    onUnmounted(() => {
      if (!mediaQuery) return
      if (mediaQuery.removeEventListener) mediaQuery.removeEventListener('change', updateIsMobile)
      else mediaQuery.removeListener(updateIsMobile)
    })

    const isLoginPage = computed(() => route.path === '/login')
    // 登录成功后（离开登录页）补拉一次角标，避免登录后角标为空直到刷新
    watch(isLoginPage, (login) => { if (!login && localStorage.getItem('token')) loadBadges() })
    const isAdmin = computed(() => store.getters.isAdmin)
    const activeMenu = computed(() => route.path)
    const pageTitle = computed(() => TITLES[route.path] || '工作台')
    const username = computed(() => store.state.user?.realName || store.state.user?.username || '管理员')
    const userInitial = computed(() => (username.value || '管').slice(0, 1))
    const onMenuButton = () => {
      if (isMobile.value) drawerVisible.value = true
      else collapsed.value = !collapsed.value
    }
    const handleCommand = (command) => {
      if (command === 'logout') {
        store.dispatch('logout')
        ElMessage.success('已退出登录')
        router.push('/login')
      }
    }
    return {
      zhCn, collapsed, drawerVisible, isMobile, isLoginPage, isAdmin, activeMenu,
      pageTitle, username, userInitial, onMenuButton, handleCommand,
      pendingApprovals, unhandledWarnings
    }
  }
}
</script>

<style lang="scss" scoped>
#app { height: 100vh; color: var(--ld-ink-900); }
.layout { height: 100vh; }

// ── 侧栏 ──────────────────────────────────────────────────
.sidebar {
  background: linear-gradient(180deg, #14283f 0%, #112238 100%);
  border-right: 1px solid rgba(255, 255, 255, 0.05);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  :deep(.el-menu) {
    border-right: none;
    flex: 1;
    padding: 8px 8px 0;
    overflow-y: auto;
    background: transparent;
  }
  :deep(.el-menu-item) {
    height: 42px;
    line-height: 42px;
    margin: 2px 0;
    border-radius: 5px;
    font-size: 13.5px;
    .el-icon { font-size: 17px; margin-right: 10px; }
    &:hover { background: rgba(255, 255, 255, 0.06) !important; }
    &.is-active {
      background: rgba(255, 255, 255, 0.11) !important;
      color: #fff !important;
      position: relative;
      &::before {
        content: ''; position: absolute; left: 0; top: 10px; bottom: 10px;
        width: 3px; border-radius: 0 3px 3px 0; background: #7fb0e8;
      }
    }
  }
}

.sidebar-logo {
  height: 60px;
  flex: none;
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 0 18px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  color: #fff;
  white-space: nowrap;
  &.is-collapsed { padding: 0 15px; }
  .logo-mark {
    flex: none;
    width: 32px; height: 32px;
    border-radius: 6px;
    background: linear-gradient(135deg, #e8eff7 0%, #c6d8ec 100%);
    color: var(--ld-brand-900);
    display: flex; align-items: center; justify-content: center;
    font-size: 17px; font-weight: 700;
    font-family: 'STSong', 'SimSun', serif;
  }
  .logo-text { display: flex; flex-direction: column; line-height: 1.15; }
  .logo-text b { font-size: 14px; font-weight: 600; letter-spacing: 0.5px; }
  .logo-text small { font-size: 8px; letter-spacing: 1.2px; color: #8fa6c0; margin-top: 3px; }
}

.menu-section {
  padding: 16px 12px 6px;
  font-size: 10px;
  letter-spacing: 1.5px;
  color: #6f86a2;
  text-transform: uppercase;
  font-weight: 600;
}

.menu-badge {
  display: inline-block;
  min-width: 17px;
  height: 17px;
  line-height: 17px;
  padding: 0 5px;
  margin-left: 8px;
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.16);
  color: #fff;
  font-size: 10px;
  text-align: center;
  font-variant-numeric: tabular-nums;
  &--danger { background: #b3261e; }
}

.sidebar-foot {
  flex: none;
  height: 38px;
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 0 18px;
  border-top: 1px solid rgba(255, 255, 255, 0.07);
  font-size: 11px;
  color: #8fa6c0;
  .status-dot { width: 6px; height: 6px; border-radius: 50%; background: #4fc98a; box-shadow: 0 0 0 3px rgba(79, 201, 138, 0.15); }
  .version { margin-left: auto; color: #5f7691; }
}

:deep(.mobile-drawer) {
  .el-drawer__body { padding: 0; background: linear-gradient(180deg, #14283f 0%, #112238 100%); }
  .el-menu { border-right: none; padding: 8px; background: transparent; }
  .el-menu-item {
    height: 44px; line-height: 44px; margin: 2px 0; border-radius: 5px; font-size: 14px;
    &.is-active { background: rgba(255, 255, 255, 0.11) !important; color: #fff !important; }
  }
}

// ── 主区 ──────────────────────────────────────────────────
.main { min-width: 0; }
.topbar {
  height: 60px;
  background: var(--ld-paper-0);
  border-bottom: 1px solid var(--ld-paper-200);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  .topbar-left, .topbar-right { display: flex; align-items: center; gap: 12px; }
  .topbar-divider { width: 1px; height: 20px; background: var(--ld-paper-200); }
}

.icon-btn {
  position: relative;
  width: 34px; height: 34px;
  display: inline-flex; align-items: center; justify-content: center;
  border: none; border-radius: 5px;
  background: transparent;
  color: var(--ld-ink-500);
  font-size: 18px;
  cursor: pointer;
  transition: background 140ms ease, color 140ms ease;
  &:hover { background: var(--ld-paper-100); color: var(--ld-brand-700); }
  &:focus-visible { outline: 2px solid var(--ld-brand-500); outline-offset: 2px; }
  &.notify .notify-dot {
    position: absolute; top: 5px; right: 5px;
    width: 7px; height: 7px; border-radius: 50%;
    background: var(--ld-danger);
    border: 1.5px solid var(--ld-paper-0);
  }
}

.crumbs {
  display: flex; align-items: center; gap: 8px; font-size: 13px;
  .crumbs-root { color: var(--ld-ink-500); }
  .crumbs-arrow { color: var(--ld-ink-400); font-size: 11px; }
  .crumbs-current { color: var(--ld-ink-900); font-weight: 600; }
}

.user-chip {
  display: flex; align-items: center; gap: 9px; cursor: pointer;
  padding: 4px 6px; border-radius: 6px;
  transition: background 140ms ease;
  &:hover { background: var(--ld-paper-100); }
  .user-avatar { background: var(--ld-brand-700); color: #fff; font-size: 13px; font-weight: 600; }
  .user-meta { display: flex; flex-direction: column; line-height: 1.2; }
  .user-meta b { font-size: 13px; font-weight: 600; color: var(--ld-ink-900); }
  .user-meta small { font-size: 10px; color: var(--ld-ink-500); margin-top: 2px; }
  .user-caret { font-size: 11px; color: var(--ld-ink-400); margin-left: 2px; }
}

.content { background: var(--ld-paper-50); padding: 22px 24px 32px; }

@media (max-width: 767px) {
  .topbar { padding: 0 12px; }
  .crumbs { display: none; }
  .topbar-left .topbar-divider { display: none; }
  .user-meta, .user-caret { display: none; }
  .content { padding: 14px 12px 24px; }
}
</style>
