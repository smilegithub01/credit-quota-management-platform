<template>
  <el-config-provider :locale="zhCn">
    <div id="app">
      <!-- 登录页：裸页，不带导航 -->
      <router-view v-if="isLoginPage" />

      <!-- 业务页：现代浅色顶栏 + 轻盈白底侧栏 + 内容区 -->
      <el-container v-else class="layout">
        <!-- 桌面侧栏 -->
        <el-aside v-if="!isMobile" :width="collapsed ? '68px' : '228px'" class="sidebar">
          <div class="sidebar-logo" :class="{ 'is-collapsed': collapsed }" @click="$router.push('/dashboard')">
            <span class="logo-mark">
              <el-icon><DataLine /></el-icon>
            </span>
            <span v-if="!collapsed" class="logo-text">
              <b>{{ isLedgerScope ? '授信额度管控平台' : '信贷额度 AI 工作台' }}</b>
              <small>CREDIT QUOTA WORKBENCH</small>
            </span>
          </div>

          <el-menu
            :default-active="activeMenu"
            :collapse="collapsed"
            :collapse-transition="false"
            background-color="transparent"
            text-color="#475569"
            active-text-color="#2563EB"
            router
          >
            <div class="menu-section" v-if="!collapsed"><span>业务办理</span></div>
            <el-menu-item index="/dashboard">
              <el-icon><Odometer /></el-icon><template #title>工作台</template>
            </el-menu-item>
            <el-menu-item index="/preflight">
              <el-icon><Aim /></el-icon><template #title>业务前预检试算</template>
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
            <el-menu-item index="/customer">
              <el-icon><User /></el-icon><template #title>客户管理</template>
            </el-menu-item>
            <el-menu-item index="/approval">
              <el-icon><DocumentChecked /></el-icon>
              <span v-if="collapsed && pendingApprovals" class="collapsed-dot"></span>
              <template #title>
                <span>审批流程</span>
                <span v-if="pendingApprovals" class="menu-badge">{{ pendingApprovals }}</span>
              </template>
            </el-menu-item>

            <template v-if="!isLedgerScope">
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

              <div class="menu-section" v-if="!collapsed"><span>风险监控</span></div>
              <el-menu-item index="/risk/monitor">
                <el-icon><Monitor /></el-icon><template #title>风险监控</template>
              </el-menu-item>
              <el-menu-item index="/risk/warning">
                <el-icon><Warning /></el-icon>
                <span v-if="collapsed && unhandledWarnings" class="collapsed-dot collapsed-dot--danger"></span>
                <template #title>
                  <span>风险预警</span>
                  <span v-if="unhandledWarnings" class="menu-badge menu-badge--danger">{{ unhandledWarnings }}</span>
                </template>
              </el-menu-item>
              <el-menu-item index="/risk">
                <el-icon><DataAnalysis /></el-icon><template #title>风险总览</template>
              </el-menu-item>
            </template>

            <template v-if="isSimEnabled">
              <div class="menu-section" v-if="!collapsed"><span>{{ isLedgerScope ? '演练台' : '报表与工具' }}</span></div>
              <el-menu-item index="/demo">
                <el-icon><DataBoard /></el-icon><template #title>{{ isLedgerScope ? '演练台' : '演示数据' }}</template>
              </el-menu-item>
            </template>

            <template v-if="isAdmin">
              <div class="menu-section" v-if="!collapsed"><span>系统管理</span></div>
              <el-menu-item index="/system/user"><el-icon><UserFilled /></el-icon><template #title>用户管理</template></el-menu-item>
              <el-menu-item index="/system/role"><el-icon><Key /></el-icon><template #title>角色管理</template></el-menu-item>
              <el-menu-item index="/system/config"><el-icon><Setting /></el-icon><template #title>系统配置</template></el-menu-item>
              <el-menu-item index="/system/logs"><el-icon><Tickets /></el-icon><template #title>操作日志</template></el-menu-item>
            </template>
          </el-menu>

          <div class="sidebar-foot" v-if="!collapsed">
            <span class="status-dot"></span>
            <span>服务运行正常</span>
            <span class="version">v2.1</span>
          </div>
        </el-aside>

        <!-- 手机端抽屉 -->
        <el-drawer v-model="drawerVisible" direction="ltr" size="264px" :with-header="false" class="mobile-drawer">
          <div class="sidebar-logo">
            <span class="logo-mark"><el-icon><DataLine /></el-icon></span>
            <span class="logo-text"><b>{{ isLedgerScope ? '授信额度管控平台' : '信贷额度 AI 工作台' }}</b><small>CREDIT QUOTA WORKBENCH</small></span>
          </div>
          <el-menu :default-active="activeMenu" background-color="transparent" text-color="#475569"
            active-text-color="#2563EB" router @select="drawerVisible = false">
            <el-menu-item index="/dashboard"><el-icon><Odometer /></el-icon><template #title>工作台</template></el-menu-item>
            <el-menu-item index="/preflight"><el-icon><Aim /></el-icon><template #title>业务前预检试算</template></el-menu-item>
            <el-menu-item index="/quota"><el-icon><Coin /></el-icon><template #title>额度管理</template></el-menu-item>
            <el-menu-item index="/quota/product-config"><el-icon><Setting /></el-icon><template #title>产品额度配置</template></el-menu-item>
            <el-menu-item index="/query"><el-icon><DataAnalysis /></el-icon><template #title>多维查询视图</template></el-menu-item>
            <el-menu-item index="/customer"><el-icon><User /></el-icon><template #title>客户管理</template></el-menu-item>
            <el-menu-item index="/approval">
              <el-icon><DocumentChecked /></el-icon>
              <template #title>审批流程<span v-if="pendingApprovals" class="menu-badge">{{ pendingApprovals }}</span></template>
            </el-menu-item>
            <template v-if="!isLedgerScope">
              <div class="menu-section"><span>贷后管理</span></div>
              <el-menu-item index="/postloan/collateral"><el-icon><Files /></el-icon><template #title>押品台账</template></el-menu-item>
              <el-menu-item index="/postloan/inspection"><el-icon><Notebook /></el-icon><template #title>贷后检查</template></el-menu-item>
              <el-menu-item index="/postloan/classification"><el-icon><Histogram /></el-icon><template #title>五级分类</template></el-menu-item>
              <el-menu-item index="/postloan/overdue"><el-icon><AlarmClock /></el-icon><template #title>逾期催收</template></el-menu-item>
              <el-menu-item index="/postloan/review"><el-icon><Stamp /></el-icon><template #title>额度年审</template></el-menu-item>
              <div class="menu-section"><span>风险监控</span></div>
              <el-menu-item index="/risk/monitor"><el-icon><Monitor /></el-icon><template #title>风险监控</template></el-menu-item>
              <el-menu-item index="/risk/warning">
                <el-icon><Warning /></el-icon>
                <template #title>风险预警<span v-if="unhandledWarnings" class="menu-badge menu-badge--danger">{{ unhandledWarnings }}</span></template>
              </el-menu-item>
              <el-menu-item index="/risk"><el-icon><DataAnalysis /></el-icon><template #title>风险总览</template></el-menu-item>
            </template>
            <template v-if="isSimEnabled">
              <div class="menu-section"><span>{{ isLedgerScope ? '演练台' : '报表与工具' }}</span></div>
              <el-menu-item index="/demo"><el-icon><DataBoard /></el-icon><template #title>{{ isLedgerScope ? '演练台' : '演示数据' }}</template></el-menu-item>
            </template>
            <template v-if="isAdmin">
              <div class="menu-section"><span>系统管理</span></div>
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
              <div class="crumbs">
                <span class="crumbs-root">{{ pageSection }}</span>
                <span class="crumbs-sep">/</span>
                <span class="crumbs-current">{{ pageTitle }}</span>
              </div>
            </div>

            <!-- 岗位视角切换胶囊（仅切换视图焦点，不破坏真实权限校验） -->
            <div class="role-switcher" v-if="!isMobile">
              <button
                v-for="item in roleViews"
                :key="item.key"
                type="button"
                class="role-pill"
                :class="{ 'is-active': activeRoleView === item.key }"
                @click="switchRoleView(item)"
              >
                {{ item.label }}
              </button>
            </div>

            <div class="topbar-right">
              <button type="button" class="search-hint" v-if="!isMobile" @click="cmdOpen = true">
                <el-icon><Search /></el-icon>
                <span>快速指令</span>
                <kbd class="kbd-hint">⌘K</kbd>
              </button>
              <el-tooltip v-if="!isLedgerScope" content="UQMS 智能协驾" placement="bottom">
                <button
                  type="button"
                  class="icon-btn copilot-toggle"
                  :class="{ 'is-active': aiContext.copilotOpen }"
                  @click="aiContext.copilotOpen = !aiContext.copilotOpen"
                  aria-label="切换智能协驾"
                >
                  <el-icon><MagicStick /></el-icon>
                </button>
              </el-tooltip>
              <el-tooltip v-if="!isLedgerScope" content="风险预警" placement="bottom">
                <button class="icon-btn notify" @click="$router.push('/risk/warning')" aria-label="风险预警">
                  <el-icon><Bell /></el-icon>
                  <span v-if="totalBadgeCount" class="notify-badge">{{ totalBadgeCount > 99 ? '99+' : totalBadgeCount }}</span>
                </button>
              </el-tooltip>
              <el-tooltip v-if="isAdmin" content="产品额度配置" placement="bottom">
                <button class="icon-btn" @click="$router.push('/quota/product-config')" aria-label="产品额度配置">
                  <el-icon><Setting /></el-icon>
                </button>
              </el-tooltip>
              <div class="topbar-divider"></div>
              <el-dropdown @command="handleCommand" trigger="click">
                <span class="user-chip">
                  <el-avatar :size="30" class="user-avatar">{{ userInitial }}</el-avatar>
                  <span class="user-single-line">{{ userDisplayLabel }}</span>
                  <el-icon class="user-caret"><ArrowDown /></el-icon>
                </span>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="preflight">
                      <el-icon><Aim /></el-icon>业务前预检试算
                    </el-dropdown-item>
                    <el-dropdown-item command="logout" divided>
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

        <AiCopilotDrawer
          v-if="!isLedgerScope"
          v-model="aiContext.copilotOpen"
          :active-role-view="activeRoleView"
          :is-mobile="isMobile"
        />
        <CommandPalette v-model="cmdOpen" :is-admin="isAdmin" />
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
import CommandPalette from '@/components/CommandPalette.vue'
import AiCopilotDrawer from '@/components/AiCopilotDrawer.vue'
import { aiContext } from '@/utils/aiContext'
import { isLedgerScope, isSimEnabled } from '@/utils/navScope'

const TITLES = {
  '/dashboard': '工作台',
  '/preflight': '事前试算与规则预检',
  '/quota': '额度管理',
  '/quota/product-config': '产品额度配置',
  '/query': '多维查询视图',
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

const SECTIONS = {
  '/dashboard': '业务办理',
  '/preflight': '业务办理',
  '/quota': '业务办理',
  '/quota/product-config': '业务办理',
  '/query': '业务办理',
  '/customer': '业务办理',
  '/approval': '业务办理',
  '/postloan/collateral': '贷后管理',
  '/postloan/inspection': '贷后管理',
  '/postloan/classification': '贷后管理',
  '/postloan/overdue': '贷后管理',
  '/postloan/review': '贷后管理',
  '/risk': '风险监控',
  '/risk/monitor': '风险监控',
  '/risk/warning': '风险监控',
  '/demo': '报表与工具',
  '/system/user': '系统管理',
  '/system/role': '系统管理',
  '/system/config': '系统管理',
  '/system/logs': '系统管理'
}

export default {
  name: 'App',
  components: {
    CommandPalette,
    AiCopilotDrawer
  },
  setup() {
    const route = useRoute()
    const router = useRouter()
    const store = useStore()
    const collapsed = ref(false)
    const drawerVisible = ref(false)
    const isMobile = ref(false)
    const pendingApprovals = ref(0)
    const unhandledWarnings = ref(0)
    const activeRoleView = ref('handler')
    const cmdOpen = ref(false)
    let mediaQuery = null

    const roleViews = computed(() => {
      const base = [
        { key: 'handler', label: '经办岗', target: '/preflight' },
        { key: 'approver', label: '审批岗', target: '/approval' }
      ]
      if (!isLedgerScope) {
        base.push({ key: 'risk', label: '风控岗', target: '/risk/monitor' })
      }
      if (isAdmin.value) {
        base.push({ key: 'admin', label: '管理员', target: '/quota/product-config' })
      }
      return base
    })

    const updateIsMobile = () => {
      isMobile.value = mediaQuery ? mediaQuery.matches : window.innerWidth < 768
      if (isMobile.value) collapsed.value = false
    }

    const loadBadges = async () => {
      if (!localStorage.getItem('token') || route.path === '/login') return
      try {
        const res = await getDashboardSummary()
        const data = res.data || {}
        pendingApprovals.value = Number(data.pendingApprovals || 0)
        unhandledWarnings.value = isLedgerScope ? 0 : Number(data.unhandledWarnings || 0)
      } catch (e) { /* 角标非关键，失败静默 */ }
    }

    const syncRoleViewFromRoute = (path) => {
      if (path.startsWith('/approval')) activeRoleView.value = 'approver'
      else if (path.startsWith('/risk')) activeRoleView.value = 'risk'
      else if (path.startsWith('/system') || path === '/quota/product-config') activeRoleView.value = 'admin'
      else activeRoleView.value = 'handler'
    }

    const switchRoleView = (item) => {
      activeRoleView.value = item.key
      if (route.path !== item.target) {
        router.push(item.target)
      }
    }

    const onGlobalKeydown = (e) => {
      if (isLoginPage.value) return
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        cmdOpen.value = !cmdOpen.value
      }
    }

    onMounted(() => {
      mediaQuery = window.matchMedia('(max-width: 767px)')
      updateIsMobile()
      if (mediaQuery.addEventListener) mediaQuery.addEventListener('change', updateIsMobile)
      else mediaQuery.addListener(updateIsMobile)
      if (localStorage.getItem('token') && route.path !== '/login') {
        if (!store.state.user.roles || store.state.user.roles.length === 0) {
          store.dispatch('fetchCurrentUser')
        }
        loadBadges()
      }
      syncRoleViewFromRoute(route.path)
      window.addEventListener('keydown', onGlobalKeydown)
    })
    onUnmounted(() => {
      window.removeEventListener('keydown', onGlobalKeydown)
      if (!mediaQuery) return
      if (mediaQuery.removeEventListener) mediaQuery.removeEventListener('change', updateIsMobile)
      else mediaQuery.removeListener(updateIsMobile)
    })

    const isLoginPage = computed(() => route.path === '/login')
    watch(isLoginPage, (login) => { if (!login && localStorage.getItem('token')) loadBadges() })
    watch(() => route.path, syncRoleViewFromRoute)

    const isAdmin = computed(() => store.getters.isAdmin)
    const activeMenu = computed(() => route.path)
    const pageTitle = computed(() => TITLES[route.path] || '工作台')
    const pageSection = computed(() => SECTIONS[route.path] || '业务办理')
    const username = computed(() => store.state.user?.realName || store.state.user?.username || '用户')
    const roleTag = computed(() => (isAdmin.value ? '管理员' : '经办岗'))
    // Avoid duplicated labels like "系统管理员（系统管理员）"
    const userDisplayLabel = computed(() => {
      const name = username.value
      const tag = roleTag.value
      if (name.includes(tag) || (isAdmin.value && name.includes('管理员'))) return name
      return `${name}（${tag}）`
    })
    const userInitial = computed(() => (username.value || '用').slice(0, 1))
    const totalBadgeCount = computed(() => unhandledWarnings.value + pendingApprovals.value)

    const onMenuButton = () => {
      if (isMobile.value) drawerVisible.value = true
      else collapsed.value = !collapsed.value
    }
    const handleCommand = async (command) => {
      if (command === 'preflight') {
        router.push('/preflight')
      } else if (command === 'logout') {
        await store.dispatch('logout')
        ElMessage.success('已退出登录')
        router.replace('/login')
      }
    }

    return {
      zhCn,
      collapsed,
      drawerVisible,
      isMobile,
      isLoginPage,
      isAdmin,
      activeMenu,
      pageTitle,
      pageSection,
      userDisplayLabel,
      userInitial,
      onMenuButton,
      handleCommand,
      pendingApprovals,
      unhandledWarnings,
      totalBadgeCount,
      roleViews,
      activeRoleView,
      switchRoleView,
      cmdOpen,
      aiContext,
      isLedgerScope,
      isSimEnabled
    }
  }
}
</script>

<style lang="scss" scoped>
#app { height: 100vh; color: #0f172a; }
.layout { height: 100vh; background: #f5f7fa; }

/* ── 轻盈白底侧栏 ─────────────────────────────────────────── */
.sidebar {
  background: #ffffff;
  border-right: 1px solid #e2e8f0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  transition: width 180ms ease;

  :deep(.el-menu) {
    border-right: none;
    flex: 1;
    padding: 8px 10px 12px;
    overflow-y: auto;
    background: transparent;
  }

  :deep(.el-menu-item) {
    height: 38px;
    line-height: 38px;
    margin: 2px 0;
    border-radius: 8px;
    font-size: 13.5px;
    font-weight: 500;
    color: #475569;
    position: relative;

    .el-icon {
      font-size: 16px;
      margin-right: 10px;
      color: #64748b;
    }

    &:hover {
      background: #f8fafc !important;
      color: #0f172a !important;
      .el-icon { color: #334155; }
    }

    &.is-active {
      background: #eff6ff !important;
      color: #2563eb !important;
      font-weight: 600;
      .el-icon { color: #2563eb; }
    }
  }
}

.sidebar-logo {
  height: 56px;
  flex: none;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 16px;
  border-bottom: 1px solid #f1f5f9;
  cursor: pointer;
  white-space: nowrap;

  &.is-collapsed {
    justify-content: center;
    padding: 0;
  }

  .logo-mark {
    flex: none;
    width: 30px;
    height: 30px;
    border-radius: 8px;
    background: #2563eb;
    color: #ffffff;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 16px;
    box-shadow: 0 2px 6px rgba(37, 99, 235, 0.25);
  }

  .logo-text {
    display: flex;
    flex-direction: column;
    line-height: 1.15;
  }
  .logo-text b {
    font-size: 14px;
    font-weight: 700;
    color: #0f172a;
    letter-spacing: -0.01em;
  }
  .logo-text small {
    font-size: 8.5px;
    letter-spacing: 0.9px;
    color: #94a3b8;
    margin-top: 2px;
  }
}

.menu-section {
  padding: 14px 10px 4px;
  font-size: 11px;
  letter-spacing: 0.4px;
  color: #94a3b8;
  font-weight: 600;
}

.menu-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  margin-left: auto;
  border-radius: 999px;
  background: #eff6ff;
  color: #2563eb;
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;

  &--danger {
    background: #fef2f2;
    color: #dc2626;
  }
}

.collapsed-dot {
  position: absolute;
  top: 7px;
  right: 10px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2563eb;
  border: 1.5px solid #ffffff;

  &--danger { background: #dc2626; }
}

.sidebar-foot {
  flex: none;
  height: 38px;
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 0 16px;
  border-top: 1px solid #f1f5f9;
  font-size: 11.5px;
  color: #64748b;

  .status-dot {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: #10b981;
    box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.14);
  }
  .version { margin-left: auto; color: #94a3b8; }
}

:deep(.mobile-drawer) {
  .el-drawer__body { padding: 0; background: #ffffff; }
  .el-menu { border-right: none; padding: 8px 10px; background: transparent; }
  .el-menu-item {
    height: 42px;
    line-height: 42px;
    margin: 2px 0;
    border-radius: 8px;
    font-size: 14px;
    &.is-active { background: #eff6ff !important; color: #2563eb !important; font-weight: 600; }
  }
}

/* ── 主区与 56px 顶栏 ─────────────────────────────────────── */
.main { min-width: 0; }

.topbar {
  height: 56px !important;
  background: #ffffff;
  border-bottom: 1px solid #e2e8f0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0 20px;

  .topbar-left,
  .topbar-right {
    display: flex;
    align-items: center;
    gap: 10px;
    min-width: 0;
  }

  .topbar-divider {
    width: 1px;
    height: 18px;
    background: #e2e8f0;
  }
}

.icon-btn {
  position: relative;
  width: 32px;
  height: 32px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #64748b;
  font-size: 17px;
  cursor: pointer;
  transition: background 140ms ease, color 140ms ease;

  &:hover { background: #f1f5f9; color: #0f172a; }
  &:focus-visible { outline: 2px solid #2563eb; outline-offset: 2px; }
}

.notify-badge {
  position: absolute;
  top: 1px;
  right: 1px;
  min-width: 15px;
  height: 15px;
  padding: 0 4px;
  border-radius: 999px;
  background: #dc2626;
  color: #ffffff;
  font-size: 9.5px;
  font-weight: 700;
  line-height: 15px;
  text-align: center;
  border: 1.5px solid #ffffff;
  font-variant-numeric: tabular-nums;
}

.crumbs {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  white-space: nowrap;
  .crumbs-root { color: #64748b; }
  .crumbs-sep { color: #cbd5e1; }
  .crumbs-current { color: #0f172a; font-weight: 600; }
}

/* 岗位视角切换胶囊 */
.role-switcher {
  display: inline-flex;
  align-items: center;
  background: #f1f5f9;
  padding: 3px;
  border-radius: 8px;
  gap: 2px;
  flex-shrink: 0;
}

.role-pill {
  border: none;
  background: transparent;
  color: #475569;
  font-size: 12.5px;
  font-weight: 500;
  padding: 5px 12px;
  border-radius: 6px;
  cursor: pointer;
  transition: all 140ms ease;
  white-space: nowrap;

  &:hover { color: #0f172a; }
  &.is-active {
    background: #2563eb;
    color: #ffffff;
    font-weight: 600;
    box-shadow: 0 1px 2px rgba(37, 99, 235, 0.25);
  }
}

.search-hint {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  color: #64748b;
  font-size: 12.5px;
  cursor: pointer;
  transition: all 140ms ease;
  white-space: nowrap;

  &:hover {
    border-color: #cbd5e1;
    background: #ffffff;
    color: #334155;
  }
}

.kbd-hint {
  font-size: 11px;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: #94a3b8;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 4px;
  padding: 0 5px;
  line-height: 18px;
}

.copilot-toggle.is-active {
  background: #eff6ff;
  color: #2563eb;
}

.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  padding: 3px 8px 3px 3px;
  border-radius: 999px;
  transition: background 140ms ease;
  white-space: nowrap;

  &:hover { background: #f1f5f9; }
  .user-avatar {
    background: #eff6ff;
    color: #2563eb;
    font-size: 12.5px;
    font-weight: 700;
    border: 1px solid #bfdbfe;
  }
  .user-single-line {
    font-size: 13px;
    font-weight: 600;
    color: #0f172a;
  }
  .user-caret {
    font-size: 11px;
    color: #94a3b8;
  }
}

.content {
  background: #f5f7fa;
  padding: 20px 24px 28px;
  overflow-y: auto;
}

@media (max-width: 767px) {
  .topbar { padding: 0 12px; }
  .crumbs { display: none; }
  .content { padding: 14px 12px 24px; }
}
</style>
