<template>
  <el-config-provider :locale="zhCn">
  <div id="app">
    <!-- 登录页：裸页，不带导航 -->
    <router-view v-if="isLoginPage" />
    <!-- 业务页：侧边栏 + 顶栏 + 内容区 -->
    <el-container v-else class="layout">
      <el-aside v-if="!isMobile" :width="collapsed ? '64px' : '220px'" class="sidebar">
        <div class="sidebar-logo">
          <span class="logo-mark">信</span>
          <span v-if="!collapsed" class="logo-text">信贷额度管控</span>
        </div>
        <el-menu
          :default-active="activeMenu"
          :collapse="collapsed"
          background-color="#1d2129"
          text-color="#c9cdd4"
          active-text-color="#ffffff"
          router
        >
          <el-menu-item index="/dashboard">
            <el-icon><Odometer /></el-icon>
            <template #title>仪表盘</template>
          </el-menu-item>
          <el-menu-item index="/quota">
            <el-icon><Coin /></el-icon>
            <template #title>额度管理</template>
          </el-menu-item>
          <el-menu-item index="/customer">
            <el-icon><User /></el-icon>
            <template #title>客户管理</template>
          </el-menu-item>
          <el-sub-menu index="risk">
            <template #title>
              <el-icon><Warning /></el-icon>
              <span>风险管理</span>
            </template>
            <el-menu-item index="/risk">风险列表</el-menu-item>
            <el-menu-item index="/risk/monitor">风险监控</el-menu-item>
            <el-menu-item index="/risk/warning">风险预警</el-menu-item>
          </el-sub-menu>
          <el-menu-item index="/approval">
            <el-icon><DocumentChecked /></el-icon>
            <template #title>审批流程</template>
          </el-menu-item>
        </el-menu>
      </el-aside>
      <!-- 手机端：侧边栏改抽屉 -->
      <el-drawer
        v-model="drawerVisible"
        direction="ltr"
        size="220px"
        :with-header="false"
        class="mobile-drawer"
      >
        <div class="sidebar-logo">
          <span class="logo-mark">信</span>
          <span class="logo-text">信贷额度管控</span>
        </div>
        <el-menu
          :default-active="activeMenu"
          background-color="#1d2129"
          text-color="#c9cdd4"
          active-text-color="#ffffff"
          router
          @select="drawerVisible = false"
        >
          <el-menu-item index="/dashboard">
            <el-icon><Odometer /></el-icon>
            <template #title>仪表盘</template>
          </el-menu-item>
          <el-menu-item index="/quota">
            <el-icon><Coin /></el-icon>
            <template #title>额度管理</template>
          </el-menu-item>
          <el-menu-item index="/customer">
            <el-icon><User /></el-icon>
            <template #title>客户管理</template>
          </el-menu-item>
          <el-sub-menu index="risk">
            <template #title>
              <el-icon><Warning /></el-icon>
              <span>风险管理</span>
            </template>
            <el-menu-item index="/risk">风险列表</el-menu-item>
            <el-menu-item index="/risk/monitor">风险监控</el-menu-item>
            <el-menu-item index="/risk/warning">风险预警</el-menu-item>
          </el-sub-menu>
          <el-menu-item index="/approval">
            <el-icon><DocumentChecked /></el-icon>
            <template #title>审批流程</template>
          </el-menu-item>
        </el-menu>
      </el-drawer>
      <el-container class="main">
        <el-header class="topbar">
          <div class="topbar-left">
            <el-button text @click="onMenuButton">
              <el-icon><Fold v-if="!collapsed && !isMobile" /><Expand v-else-if="!isMobile" /><Menu v-else /></el-icon>
            </el-button>
            <el-breadcrumb separator="/" class="breadcrumb">
              <el-breadcrumb-item>银行信贷额度管控平台</el-breadcrumb-item>
              <el-breadcrumb-item>{{ pageTitle }}</el-breadcrumb-item>
            </el-breadcrumb>
            <span v-if="isMobile" class="mobile-title">{{ pageTitle }}</span>
          </div>
          <div class="topbar-right">
            <el-badge :value="12" class="notify">
              <el-icon><Bell /></el-icon>
            </el-badge>
            <el-dropdown @command="handleCommand">
              <span class="user-chip">
                <el-avatar :size="32" class="user-avatar">{{ userInitial }}</el-avatar>
                <span class="user-name">{{ username }}</span>
                <el-icon><ArrowDown /></el-icon>
              </span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="logout">退出登录</el-dropdown-item>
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
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useStore } from 'vuex'
import { ElMessage } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'

const TITLES = {
  '/dashboard': '仪表盘',
  '/quota': '额度管理',
  '/customer': '客户管理',
  '/risk': '风险列表',
  '/risk/monitor': '风险监控',
  '/risk/warning': '风险预警',
  '/approval': '审批流程'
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
    let mediaQuery = null
    const updateIsMobile = () => {
      isMobile.value = mediaQuery ? mediaQuery.matches : window.innerWidth < 768
      if (isMobile.value) collapsed.value = false
    }
    onMounted(() => {
      mediaQuery = window.matchMedia('(max-width: 767px)')
      updateIsMobile()
      if (mediaQuery.addEventListener) mediaQuery.addEventListener('change', updateIsMobile)
      else mediaQuery.addListener(updateIsMobile)
    })
    onUnmounted(() => {
      if (!mediaQuery) return
      if (mediaQuery.removeEventListener) mediaQuery.removeEventListener('change', updateIsMobile)
      else mediaQuery.removeListener(updateIsMobile)
    })
    const isLoginPage = computed(() => route.path === '/login')
    const activeMenu = computed(() => route.path)
    const pageTitle = computed(() => TITLES[route.path] || '首页')
    const username = computed(() => store.state.user?.username || '管理员')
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
    return { zhCn, collapsed, drawerVisible, isMobile, isLoginPage, activeMenu, pageTitle, username, userInitial, onMenuButton, handleCommand }
  }
}
</script>

<style lang="scss" scoped>
#app {
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto,
    'Helvetica Neue', Arial, 'PingFang SC', 'Microsoft YaHei', sans-serif;
  -webkit-font-smoothing: antialiased;
  -moz-osx-font-smoothing: grayscale;
  color: #1d2129;
  height: 100vh;
}
.layout { height: 100vh; }
.sidebar {
  background: #1d2129;
  overflow: hidden;
  transition: width 0.2s;
  .el-menu { border-right: none; }
  .el-menu-item.is-active { background: #0052d9 !important; }
}
.sidebar-logo {
  height: 60px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 16px;
  color: #fff;
  font-size: 16px;
  font-weight: 600;
  white-space: nowrap;
  background: #1d2129;
  .logo-mark {
    flex: none;
    width: 32px;
    height: 32px;
    border-radius: 6px;
    background: #0052d9;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 16px;
  }
}
.mobile-drawer {
  :deep(.el-drawer__body) { padding: 0; background: #1d2129; }
  .el-menu { border-right: none; }
  .el-menu-item.is-active { background: #0052d9 !important; }
}
.main { min-width: 0; }
.topbar {
  height: 60px;
  background: #fff;
  border-bottom: 1px solid #e5e6eb;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px;
  .topbar-left { display: flex; align-items: center; gap: 8px; min-width: 0; }
  .topbar-right { display: flex; align-items: center; gap: 20px; }
  .notify { cursor: pointer; font-size: 18px; color: #4e5969; }
  .mobile-title { font-size: 16px; font-weight: 600; color: #1d2129; white-space: nowrap; }
  .user-chip {
    display: flex;
    align-items: center;
    gap: 8px;
    cursor: pointer;
    .user-avatar { background: #0052d9; color: #fff; }
    .user-name { font-size: 14px; color: #1d2129; }
  }
}
.content { background: #f4f7fc; padding: 24px; }
@media (max-width: 767px) {
  .topbar {
    padding: 0 12px;
    .breadcrumb { display: none; }
    .topbar-right { gap: 12px; }
    .user-chip .user-name, .user-chip .el-icon { display: none; }
  }
  .content { padding: 12px; }
}
</style>
