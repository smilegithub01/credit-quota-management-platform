<template>
  <el-config-provider :locale="zhCn">
    <div id="app">
      <!-- 登录页：裸页，不带导航 -->
      <router-view v-if="isLoginPage" />

      <!-- 业务页：双主题顶栏 + 侧栏 + 内容区 -->
      <el-container v-else class="layout">
        <!-- 桌面侧栏 -->
        <el-aside v-if="!isMobile" :width="collapsed ? '68px' : '228px'" class="sidebar nexus-glass">
          <div class="sidebar-logo" :class="{ 'is-collapsed': collapsed }" @click="$router.push('/dashboard')">
            <span class="logo-mark">
              <el-icon><DataLine /></el-icon>
            </span>
            <span v-if="!collapsed" class="logo-text">
              <b>{{ isLedgerScope ? '额度管控' : '信贷额度 AI 工作台' }}</b>
              <small>CREDIT QUOTA WORKBENCH</small>
            </span>
          </div>

          <el-menu
            :default-active="activeMenu"
            :collapse="collapsed"
            :collapse-transition="false"
            background-color="transparent"
            router
          >
            <div class="menu-section" v-if="!collapsed"><span>额度管理</span></div>
            <el-menu-item v-if="isMenuAllowed('/dashboard')" index="/dashboard">
              <el-icon><Odometer /></el-icon><template #title>工作台</template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/quota')" index="/quota">
              <el-icon><Coin /></el-icon><template #title><span>额度台账</span><span v-if="isRouteRecommended('/quota')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/lifecycle')" index="/lifecycle">
              <el-icon><Refresh /></el-icon><template #title><span>生命周期</span></template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/query')" index="/query">
              <el-icon><DataAnalysis /></el-icon><template #title><span>多维查询视图</span><span v-if="isRouteRecommended('/query')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/preflight')" index="/preflight">
              <el-icon><Aim /></el-icon><template #title><span>业务前预检试算</span><span v-if="isRouteRecommended('/preflight')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/customer')" index="/customer">
              <el-icon><User /></el-icon><template #title><span>客户管理</span><span v-if="isRouteRecommended('/customer')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template>
            </el-menu-item>

            <div class="menu-section" v-if="!collapsed"><span>风险管控</span></div>
            <el-menu-item v-if="isMenuAllowed('/alerts')" index="/alerts">
              <el-icon><Bell /></el-icon><template #title><span>预警中心</span></template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/rules')" index="/rules">
              <el-icon><Operation /></el-icon><template #title><span>规则管理</span></template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/quota/product-config')" index="/quota/product-config">
              <el-icon><Setting /></el-icon><template #title><span>产品额度配置</span><span v-if="isRouteRecommended('/quota/product-config')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template>
            </el-menu-item>

            <div class="menu-section" v-if="!collapsed"><span>运营管理</span></div>
            <el-menu-item v-if="isMenuAllowed('/approval')" index="/approval">
              <el-icon><DocumentChecked /></el-icon>
              <span v-if="collapsed && pendingApprovals" class="collapsed-dot"></span>
              <template #title>
                <span>运维复核</span>
                <span v-if="pendingApprovals" class="menu-badge">{{ pendingApprovals }}</span>
              </template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/recon')" index="/recon">
              <el-icon><List /></el-icon><template #title><span>对账差错中心</span></template>
            </el-menu-item>

            <template v-if="!isLedgerScope && showRiskOrPostloanSection">
              <div class="menu-section" v-if="!collapsed"><span>贷后管理</span></div>
              <el-menu-item v-if="isMenuAllowed('/postloan/collateral')" index="/postloan/collateral">
                <el-icon><Files /></el-icon><template #title>押品台账</template>
              </el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/postloan/inspection')" index="/postloan/inspection">
                <el-icon><Notebook /></el-icon><template #title>贷后检查</template>
              </el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/postloan/classification')" index="/postloan/classification">
                <el-icon><Histogram /></el-icon><template #title>五级分类</template>
              </el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/postloan/overdue')" index="/postloan/overdue">
                <el-icon><AlarmClock /></el-icon><template #title>逾期催收</template>
              </el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/postloan/review')" index="/postloan/review">
                <el-icon><Stamp /></el-icon><template #title>额度年审</template>
              </el-menu-item>

              <div class="menu-section" v-if="!collapsed"><span>风险监控</span></div>
              <el-menu-item v-if="isMenuAllowed('/risk/monitor')" index="/risk/monitor">
                <el-icon><Monitor /></el-icon><template #title>风险监控</template>
              </el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/risk/warning')" index="/risk/warning">
                <el-icon><Warning /></el-icon>
                <span v-if="collapsed && unhandledWarnings" class="collapsed-dot collapsed-dot--danger"></span>
                <template #title>
                  <span>风险预警</span>
                  <span v-if="unhandledWarnings" class="menu-badge menu-badge--danger">{{ unhandledWarnings }}</span>
                </template>
              </el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/risk')" index="/risk">
                <el-icon><DataAnalysis /></el-icon><template #title>风险总览</template>
              </el-menu-item>
            </template>

            <template v-if="isSimEnabled && isMenuAllowed('/demo')">
              <div class="menu-section" v-if="!collapsed"><span>{{ isLedgerScope ? '演练台' : '报表与工具' }}</span></div>
              <el-menu-item v-if="isMenuAllowed('/demo')" index="/demo">
                <el-icon><DataBoard /></el-icon><template #title>{{ isLedgerScope ? '演练台' : '演示数据' }}</template>
              </el-menu-item>
            </template>

            <template v-if="isAdmin && isMenuAllowed('/system/user')">
              <div class="menu-section" v-if="!collapsed"><span>系统管理</span></div>
              <el-menu-item v-if="isMenuAllowed('/system/user')" index="/system/user"><el-icon><UserFilled /></el-icon><template #title>用户管理</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/system/role')" index="/system/role"><el-icon><Key /></el-icon><template #title>角色管理</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/system/config')" index="/system/config"><el-icon><Setting /></el-icon><template #title>系统配置</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/system/logs')" index="/system/logs"><el-icon><Tickets /></el-icon><template #title>操作日志</template></el-menu-item>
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
            <span class="logo-text"><b>{{ isLedgerScope ? '额度管控' : '信贷额度 AI 工作台' }}</b><small>CREDIT QUOTA WORKBENCH</small></span>
          </div>
          <div class="drawer-role-switcher">
            <button
              v-for="item in roleViews"
              :key="item.key"
              type="button"
              class="role-pill"
              :class="{ 'is-active': activeRoleView === item.key }"
              @click="switchRoleView(item); drawerVisible = false"
            >
              {{ item.label }}
            </button>
          </div>
          <el-menu :default-active="activeMenu" background-color="transparent" router @select="drawerVisible = false">
            <div class="menu-section"><span>额度管理</span></div>
            <el-menu-item v-if="isMenuAllowed('/dashboard')" index="/dashboard"><el-icon><Odometer /></el-icon><template #title>工作台</template></el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/quota')" index="/quota"><el-icon><Coin /></el-icon><template #title><span>额度台账</span><span v-if="isRouteRecommended('/quota')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template></el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/lifecycle')" index="/lifecycle"><el-icon><Refresh /></el-icon><template #title>生命周期</template></el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/query')" index="/query"><el-icon><DataAnalysis /></el-icon><template #title><span>多维查询视图</span><span v-if="isRouteRecommended('/query')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template></el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/preflight')" index="/preflight"><el-icon><Aim /></el-icon><template #title><span>业务前预检试算</span><span v-if="isRouteRecommended('/preflight')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template></el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/customer')" index="/customer"><el-icon><User /></el-icon><template #title><span>客户管理</span><span v-if="isRouteRecommended('/customer')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template></el-menu-item>
            <div class="menu-section"><span>风险管控</span></div>
            <el-menu-item v-if="isMenuAllowed('/alerts')" index="/alerts"><el-icon><Bell /></el-icon><template #title>预警中心</template></el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/rules')" index="/rules"><el-icon><Operation /></el-icon><template #title>规则管理</template></el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/quota/product-config')" index="/quota/product-config"><el-icon><Setting /></el-icon><template #title><span>产品额度配置</span><span v-if="isRouteRecommended('/quota/product-config')" class="role-focus-tag">{{ currentRoleConfig.badgeText }}</span></template></el-menu-item>
            <div class="menu-section"><span>运营管理</span></div>
            <el-menu-item v-if="isMenuAllowed('/approval')" index="/approval">
              <el-icon><DocumentChecked /></el-icon>
              <template #title>运维复核<span v-if="pendingApprovals" class="menu-badge">{{ pendingApprovals }}</span></template>
            </el-menu-item>
            <el-menu-item v-if="isMenuAllowed('/recon')" index="/recon"><el-icon><List /></el-icon><template #title>对账差错中心</template></el-menu-item>
            <template v-if="!isLedgerScope && showRiskOrPostloanSection">
              <div class="menu-section"><span>贷后管理</span></div>
              <el-menu-item v-if="isMenuAllowed('/postloan/collateral')" index="/postloan/collateral"><el-icon><Files /></el-icon><template #title>押品台账</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/postloan/inspection')" index="/postloan/inspection"><el-icon><Notebook /></el-icon><template #title>贷后检查</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/postloan/classification')" index="/postloan/classification"><el-icon><Histogram /></el-icon><template #title>五级分类</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/postloan/overdue')" index="/postloan/overdue"><el-icon><AlarmClock /></el-icon><template #title>逾期催收</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/postloan/review')" index="/postloan/review"><el-icon><Stamp /></el-icon><template #title>额度年审</template></el-menu-item>
              <div class="menu-section"><span>风险监控</span></div>
              <el-menu-item v-if="isMenuAllowed('/risk/monitor')" index="/risk/monitor"><el-icon><Monitor /></el-icon><template #title>风险监控</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/risk/warning')" index="/risk/warning">
                <el-icon><Warning /></el-icon>
                <template #title>风险预警<span v-if="unhandledWarnings" class="menu-badge menu-badge--danger">{{ unhandledWarnings }}</span></template>
              </el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/risk')" index="/risk"><el-icon><DataAnalysis /></el-icon><template #title>风险总览</template></el-menu-item>
            </template>
            <template v-if="isSimEnabled && isMenuAllowed('/demo')">
              <div class="menu-section"><span>{{ isLedgerScope ? '演练台' : '报表与工具' }}</span></div>
              <el-menu-item v-if="isMenuAllowed('/demo')" index="/demo"><el-icon><DataBoard /></el-icon><template #title>{{ isLedgerScope ? '演练台' : '演示数据' }}</template></el-menu-item>
            </template>
            <template v-if="isAdmin && isMenuAllowed('/system/user')">
              <div class="menu-section"><span>系统管理</span></div>
              <el-menu-item v-if="isMenuAllowed('/system/user')" index="/system/user"><el-icon><UserFilled /></el-icon><template #title>用户管理</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/system/role')" index="/system/role"><el-icon><Key /></el-icon><template #title>角色管理</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/system/config')" index="/system/config"><el-icon><Setting /></el-icon><template #title>系统配置</template></el-menu-item>
              <el-menu-item v-if="isMenuAllowed('/system/logs')" index="/system/logs"><el-icon><Tickets /></el-icon><template #title>操作日志</template></el-menu-item>
            </template>
          </el-menu>
        </el-drawer>

        <el-container class="main" direction="vertical">
          <el-header class="topbar nexus-glass">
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
              <button
                type="button"
                class="search-hint"
                v-if="!isMobile"
                title="快速指令 (⌘K)"
                aria-label="快速指令"
                @click="cmdOpen = true"
              >
                <el-icon><Search /></el-icon>
                <span>快速指令</span>
                <kbd class="kbd-hint">⌘K</kbd>
              </button>
              <div class="theme-switch" role="group" aria-label="界面模式切换">
                <button
                  type="button"
                  class="theme-switch__btn"
                  :class="{ 'is-active': !isDark }"
                  :aria-pressed="String(!isDark)"
                  title="浅色账本模式"
                  @click="setTheme('light')"
                >
                  <el-icon><Sunny /></el-icon>
                  <span v-if="!isMobile" class="theme-switch__label">浅色账本</span>
                </button>
                <button
                  type="button"
                  class="theme-switch__btn theme-switch__btn--ai"
                  :class="{ 'is-active': isDark }"
                  :aria-pressed="String(isDark)"
                  title="切换为深色 AI 指挥舱"
                  @click="setTheme('dark')"
                >
                  <el-icon><MagicStick /></el-icon>
                  <span v-if="!isMobile" class="theme-switch__label">AI 指挥舱</span>
                </button>
              </div>
              <el-tooltip content="UQMS 智能协驾" placement="bottom">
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

          <el-main class="content nexus-ambient">
            <RoleViewBanner
              :pending-approvals="pendingApprovals"
              :unhandled-warnings="unhandledWarnings"
            />
            <router-view />
          </el-main>
        </el-container>

        <AiCopilotDrawer
          v-model="aiContext.copilotOpen"
          :active-role-view="activeRoleView"
          :is-mobile="isMobile"
          :docked="aiContext.copilotDocked"
          @toggle-dock="toggleCopilotDock"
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
import RoleViewBanner from '@/components/RoleViewBanner.vue'
import { aiContext } from '@/utils/aiContext'
import { isLedgerScope, isSimEnabled } from '@/utils/navScope'
import {
  activeRoleView,
  currentRoleConfig,
  getAvailableRoleViews,
  setRoleView,
  ensureValidRoleView,
  isRouteRecommended,
  isMenuAllowedForRole
} from '@/utils/roleView'
import { applyTheme, currentTheme } from '@/utils/theme'

const TITLES = {
  '/dashboard': '工作台',
  '/preflight': '事前试算与规则预检',
  '/quota': '额度台账',
  '/lifecycle': '额度生命周期',
  '/quota/product-config': '产品额度配置',
  '/query': '多维查询视图',
  '/customer': '客户管理',
  '/alerts': '预警中心',
  '/rules': '规则管理',
  '/recon': '对账差错中心',
  '/risk': '风险总览',
  '/risk/monitor': '风险监控',
  '/risk/warning': '风险预警',
  '/approval': '运维复核',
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
  '/dashboard': '额度管理',
  '/preflight': '额度管理',
  '/quota': '额度管理',
  '/lifecycle': '额度管理',
  '/query': '额度管理',
  '/customer': '额度管理',
  '/alerts': '风险管控',
  '/rules': '风险管控',
  '/quota/product-config': '风险管控',
  '/approval': '运营管理',
  '/recon': '运营管理',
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
    AiCopilotDrawer,
    RoleViewBanner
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
    const cmdOpen = ref(false)
    let mediaQuery = null
    let compactQuery = null

    const isDark = computed(() => currentTheme.value === 'dark')
    const setTheme = (mode) => applyTheme(mode)

    const DOCK_KEY = 'uqms.copilot.dock'
    const AUTO_OPEN_KEY = 'uqms.copilot.autoOpened'
    let savedDock = null
    let autoOpened = false
    try {
      savedDock = localStorage.getItem(DOCK_KEY)
      autoOpened = localStorage.getItem(AUTO_OPEN_KEY) === '1'
    } catch (e) { /* 隐私模式忽略偏好读取 */ }
    const preferredDock = ref(savedDock === null ? null : savedDock === '1')
    let wideQuery = null

    const syncDockLayout = () => {
      const wide = wideQuery ? wideQuery.matches : window.innerWidth >= 1440
      const shouldDock = !isMobile.value && wide && preferredDock.value !== false
      aiContext.copilotDocked = shouldDock
      if (shouldDock && !autoOpened && preferredDock.value === null) {
        aiContext.copilotOpen = true
        autoOpened = true
        try { localStorage.setItem(AUTO_OPEN_KEY, '1') } catch (e) { /* 忽略 */ }
      }
    }

    const toggleCopilotDock = () => {
      const next = !aiContext.copilotDocked
      preferredDock.value = next
      aiContext.copilotDocked = next
      if (next) aiContext.copilotOpen = true
      try { localStorage.setItem(DOCK_KEY, next ? '1' : '0') } catch (e) { /* 忽略 */ }
    }

    const roleViews = computed(() => getAvailableRoleViews(isAdmin.value))

    const updateIsMobile = () => {
      isMobile.value = mediaQuery ? mediaQuery.matches : window.innerWidth < 768
      if (isMobile.value) {
        collapsed.value = false
      } else if (compactQuery ? compactQuery.matches : window.innerWidth <= 900) {
        collapsed.value = true
      }
    }

    const updateCompactSidebar = (e) => {
      if (isMobile.value) return
      const isCompact = e && typeof e.matches === 'boolean' ? e.matches : window.innerWidth <= 900
      if (isCompact) collapsed.value = true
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

    const isMenuAllowed = (path) => isMenuAllowedForRole(path, isAdmin.value)
    const showRiskOrPostloanSection = computed(() =>
      isMenuAllowed('/postloan/collateral') || isMenuAllowed('/risk/monitor')
    )

    const switchRoleView = (item) => {
      const cfg = setRoleView(item.key)
      if (!isMenuAllowedForRole(route.path, isAdmin.value) || (cfg.defaultRoute && route.path !== cfg.defaultRoute)) {
        router.replace(cfg.defaultRoute || '/dashboard')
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
      compactQuery = window.matchMedia('(max-width: 900px)')
      wideQuery = window.matchMedia('(min-width: 1440px)')
      updateIsMobile()
      if (mediaQuery.addEventListener) mediaQuery.addEventListener('change', updateIsMobile)
      else mediaQuery.addListener(updateIsMobile)
      if (compactQuery.addEventListener) compactQuery.addEventListener('change', updateCompactSidebar)
      else compactQuery.addListener(updateCompactSidebar)
      if (wideQuery.addEventListener) wideQuery.addEventListener('change', syncDockLayout)
      else wideQuery.addListener(syncDockLayout)
      syncDockLayout()
      if (localStorage.getItem('token') && route.path !== '/login') {
        if (!store.state.user.roles || store.state.user.roles.length === 0) {
          store.dispatch('fetchCurrentUser')
        }
        loadBadges()
      }
      ensureValidRoleView(isAdmin.value)
      window.addEventListener('keydown', onGlobalKeydown)
    })
    onUnmounted(() => {
      window.removeEventListener('keydown', onGlobalKeydown)
      if (mediaQuery) {
        if (mediaQuery.removeEventListener) mediaQuery.removeEventListener('change', updateIsMobile)
        else mediaQuery.removeListener(updateIsMobile)
      }
      if (compactQuery) {
        if (compactQuery.removeEventListener) compactQuery.removeEventListener('change', updateCompactSidebar)
        else compactQuery.removeListener(updateCompactSidebar)
      }
      if (wideQuery) {
        if (wideQuery.removeEventListener) wideQuery.removeEventListener('change', syncDockLayout)
        else wideQuery.removeListener(syncDockLayout)
      }
    })

    const isAdmin = computed(() => store.getters.isAdmin)
    const isLoginPage = computed(() => route.path === '/login')
    watch(isLoginPage, (login) => { if (!login && localStorage.getItem('token')) loadBadges() })
    watch(isAdmin, (val) => ensureValidRoleView(val))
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
      currentRoleConfig,
      isRouteRecommended,
      isMenuAllowed,
      showRiskOrPostloanSection,
      switchRoleView,
      cmdOpen,
      aiContext,
      isLedgerScope,
      isSimEnabled,
      isDark,
      setTheme,
      toggleCopilotDock
    }
  }
}
</script>

<style lang="scss" scoped>
#app { height: 100vh; color: var(--text); background: var(--bg); }
.layout { height: 100vh; background: var(--bg); }

/* ── 侧栏（随双主题变量切换） ──────────────────────────────── */
.sidebar {
  background: var(--surface);
  border-right: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  overflow: hidden;
  z-index: 2;
  transition: width 180ms ease, background-color 160ms ease, border-color 160ms ease;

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
    color: var(--text-regular);
    position: relative;

    .el-icon {
      font-size: 16px;
      margin-right: 10px;
      color: var(--muted);
    }

    &:hover {
      background: var(--surface-hover) !important;
      color: var(--text) !important;
      .el-icon { color: var(--text); }
    }

    &.is-active {
      background: var(--active-bg) !important;
      color: var(--exposure-solid) !important;
      font-weight: 600;
      .el-icon { color: var(--exposure-solid); }
      &::before {
        content: '';
        position: absolute;
        left: 0;
        top: 8px;
        bottom: 8px;
        width: 3px;
        border-radius: 0 3px 3px 0;
        background: var(--exposure);
        box-shadow: 0 0 10px var(--ai-ring);
      }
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
  border-bottom: 1px solid var(--border);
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
    background: var(--exposure);
    color: var(--on-solid);
    box-shadow: 0 0 0 3px var(--ai-ring);
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 16px;
    box-shadow: var(--shadow-sm);
  }

  .logo-text {
    display: flex;
    flex-direction: column;
    line-height: 1.15;
  }
  .logo-text b {
    font-size: 14px;
    font-weight: 700;
    color: var(--text);
    letter-spacing: -0.01em;
  }
  .logo-text small {
    font-size: 8.5px;
    letter-spacing: 0.9px;
    color: var(--muted);
    margin-top: 2px;
    font-family: var(--font-mono);
  }
}

.menu-section {
  padding: 14px 10px 4px;
  font-size: 11px;
  letter-spacing: 0.4px;
  color: var(--muted);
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
  background: var(--active-bg);
  color: var(--exposure-solid);
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;

  &--danger {
    background: var(--danger-bg);
    color: var(--danger);
  }
}

.collapsed-dot {
  position: absolute;
  top: 7px;
  right: 10px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--exposure-solid);
  border: 1.5px solid var(--surface);

  &--danger { background: var(--danger); }
}

.sidebar-foot {
  flex: none;
  height: 38px;
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 0 16px;
  border-top: 1px solid var(--border);
  font-size: 11.5px;
  color: var(--muted);

  .status-dot {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: var(--status-ok);
    box-shadow: 0 0 0 3px var(--status-ok-ring);
  }
  .version {
    margin-left: auto;
    color: var(--muted);
    font-family: var(--font-mono);
  }
}

:deep(.mobile-drawer) {
  .el-drawer__body { padding: 0; background: var(--surface); }
  .el-menu { border-right: none; padding: 8px 10px; background: transparent; }
  .el-menu-item {
    height: 42px;
    line-height: 42px;
    margin: 2px 0;
    border-radius: 8px;
    font-size: 14px;
    color: var(--text-regular);
    &:hover { background: var(--surface-hover) !important; color: var(--text) !important; }
    &.is-active { background: var(--active-bg) !important; color: var(--exposure-solid) !important; font-weight: 600; }
  }
}

/* ── 主区与 56px 顶栏 ─────────────────────────────────────── */
.main {
  flex: 1 1 auto;
  min-width: 0;
  width: 0;
  flex-direction: column;
  overflow: hidden;
}

.topbar {
  width: 100%;
  height: 56px !important;
  background: var(--surface);
  border-bottom: 1px solid var(--border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: nowrap;
  flex-shrink: 0;
  box-sizing: border-box;
  gap: 12px;
  padding: 0 20px;
  z-index: 1;
  transition: background-color 160ms ease, border-color 160ms ease;

  .topbar-left {
    display: flex;
    align-items: center;
    gap: 10px;
    min-width: 0;
    flex: 1 1 auto;
    overflow: hidden;
  }

  .topbar-right {
    display: flex;
    align-items: center;
    gap: 10px;
    min-width: 0;
    flex: 0 1 auto;
  }

  .topbar-divider {
    width: 1px;
    height: 18px;
    background: var(--border);
    flex-shrink: 0;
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
  color: var(--muted);
  font-size: 17px;
  cursor: pointer;
  flex-shrink: 0;
  transition: background 140ms ease, color 140ms ease;

  &:hover { background: var(--surface-hover); color: var(--text); }
  &:focus-visible { outline: 2px solid var(--exposure-solid); outline-offset: 2px; }
}

.theme-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  height: 32px;
  padding: 3px;
  border-radius: 9px;
  border: 1px solid var(--border);
  background: var(--surface-sunken);
  flex-shrink: 0;
}

.theme-switch__btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 24px;
  padding: 0 9px;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition: background 160ms var(--nexus-ease), color 160ms var(--nexus-ease), box-shadow 160ms var(--nexus-ease);

  .el-icon { font-size: 13px; }

  &:hover { color: var(--text); }

  &.is-active {
    background: var(--exposure-solid);
    color: var(--on-solid);
    box-shadow: var(--shadow-sm);
  }

  &.theme-switch__btn--ai.is-active {
    background: linear-gradient(135deg, var(--ai), var(--exposure-solid));
    box-shadow: 0 0 0 2px var(--ai-ring);
    color: var(--on-solid);
  }

  &:focus-visible {
    outline: 2px solid var(--exposure-solid);
    outline-offset: 2px;
  }
}

.notify-badge {
  position: absolute;
  top: 1px;
  right: 1px;
  min-width: 15px;
  height: 15px;
  padding: 0 4px;
  border-radius: 999px;
  background: var(--danger);
  color: var(--on-solid);
  font-size: 9.5px;
  font-weight: 700;
  line-height: 15px;
  text-align: center;
  border: 1.5px solid var(--surface);
  font-variant-numeric: tabular-nums;
}

.crumbs {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  white-space: nowrap;
  min-width: 0;
  overflow: hidden;
  .crumbs-root { color: var(--muted); flex-shrink: 0; }
  .crumbs-sep { color: var(--border-strong); flex-shrink: 0; }
  .crumbs-current {
    color: var(--text);
    font-weight: 600;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
  }
}

/* 岗位视角切换胶囊 */
.role-switcher {
  display: inline-flex;
  align-items: center;
  background: var(--surface-sunken);
  border: 1px solid var(--border);
  padding: 3px;
  border-radius: 8px;
  gap: 2px;
  flex-shrink: 0;
}

.role-pill {
  border: none;
  background: transparent;
  color: var(--muted);
  font-size: 12.5px;
  font-weight: 500;
  padding: 5px 12px;
  border-radius: 6px;
  cursor: pointer;
  transition: all 140ms ease;
  white-space: nowrap;
  flex-shrink: 0;

  &:hover { color: var(--text); }
  &.is-active {
    background: var(--exposure);
    color: var(--on-solid);
    font-weight: 600;
    box-shadow: var(--shadow-sm);
  }
}

.search-hint {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--surface-sunken);
  color: var(--muted);
  font-size: 12.5px;
  cursor: pointer;
  transition: all 140ms ease;
  white-space: nowrap;

  &:hover {
    border-color: var(--border-strong);
    background: var(--surface-hover);
    color: var(--text);
  }
}

.kbd-hint {
  font-size: 11px;
  font-family: var(--font-mono);
  color: var(--muted);
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 4px;
  padding: 0 5px;
  line-height: 18px;
}

.copilot-toggle.is-active {
  background: var(--ai-bg);
  color: var(--ai);
  box-shadow: 0 0 0 3px var(--ai-ring);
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
  min-width: 0;

  &:hover { background: var(--surface-hover); }
  .user-avatar {
    background: var(--active-bg);
    color: var(--exposure-solid);
    font-size: 12.5px;
    font-weight: 700;
    border: 1px solid var(--active-border);
    flex-shrink: 0;
  }
  .user-single-line {
    font-size: 13px;
    font-weight: 600;
    color: var(--text);
    overflow: hidden;
    text-overflow: ellipsis;
    max-width: 160px;
  }
  .user-caret {
    font-size: 11px;
    color: var(--muted);
  }
}

.content {
  width: 100%;
  min-width: 0;
  box-sizing: border-box;
  background: var(--bg);
  padding: 20px 24px 28px;
  overflow-x: hidden;
  overflow-y: auto;
  transition: background-color 160ms ease;
}

.role-focus-tag {
  margin-left: auto;
  padding: 0 5px;
  height: 17px;
  line-height: 17px;
  border-radius: 4px;
  font-size: 10px;
  font-weight: 600;
  background: var(--active-bg);
  color: var(--exposure-solid);
  border: 1px solid var(--active-border);
}

.drawer-role-switcher {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 10px 12px 6px;
  border-bottom: 1px solid var(--border);
}

@media (max-width: 1280px) {
  .topbar {
    padding: 0 14px;
    gap: 8px;

    .topbar-left,
    .topbar-right {
      gap: 8px;
    }
  }
  .role-pill { padding: 5px 9px; font-size: 12px; }
  .search-hint {
    padding: 0 9px;
    span,
    .kbd-hint { display: none; }
  }
  .theme-switch__btn {
    padding: 0 8px;
    .theme-switch__label { display: none; }
  }
  .user-chip .user-single-line { max-width: 120px; }
}

@media (max-width: 1024px) {
  .topbar {
    padding: 0 12px;
    gap: 6px;

    .topbar-left,
    .topbar-right {
      gap: 6px;
    }
    .topbar-divider { display: none; }
  }
  .crumbs {
    .crumbs-root,
    .crumbs-sep { display: none; }
  }
  .role-pill { padding: 4px 8px; font-size: 11.5px; }
  .user-chip {
    gap: 6px;
    padding: 2px 6px 2px 2px;
    .user-single-line { max-width: 84px; }
  }
}

@media (max-width: 900px) {
  .topbar {
    padding: 0 10px;
    gap: 4px;

    .topbar-left,
    .topbar-right {
      gap: 4px;
    }
  }
  .icon-btn {
    width: 28px;
    height: 28px;
    font-size: 16px;
  }
  .theme-switch {
    height: 28px;
    padding: 2px;
  }
  .theme-switch__btn {
    height: 22px;
    padding: 0 6px;
  }
  .search-hint {
    height: 28px;
    padding: 0 7px;
  }
  .crumbs-current {
    max-width: 96px;
  }
  .role-switcher {
    padding: 2px;
  }
  .role-pill {
    padding: 3px 6px;
    font-size: 11px;
  }
  .user-chip {
    flex-shrink: 0;
    gap: 4px;
    padding: 2px 4px 2px 2px;
    .user-single-line { max-width: 76px; font-size: 12px; }
  }
  .content { padding: 16px 14px 24px; }
}

@media (max-width: 767px) {
  .topbar { padding: 0 12px; }
  .crumbs { display: none; }
  .theme-switch__btn { padding: 0 7px; }
  .user-chip .user-single-line { max-width: 108px; }
  .content { padding: 14px 12px 24px; }
}
</style>
