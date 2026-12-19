<template>
  <div class="login-container">
    <!-- 圣诞氛围：飘雪 + 彩灯，纯装饰，不挡操作 -->
    <div class="snowfall" aria-hidden="true">
      <span
        v-for="n in 24"
        :key="n"
        :style="{
          left: ((n * 37) % 100) + '%',
          animationDuration: (7 + (n % 5) * 1.6) + 's',
          animationDelay: (-(n % 7) * 1.1) + 's',
          fontSize: (10 + (n % 3) * 5) + 'px',
          opacity: 0.55 + (n % 4) * 0.12
        }"
      >❄</span>
    </div>
    <div class="xmas-lights" aria-hidden="true">
      <span v-for="n in 18" :key="n" :style="{ animationDelay: ((n % 6) * 0.22) + 's' }"></span>
    </div>

    <div class="brand-wall">
      <div class="brand-grid"></div>
      <div class="brand-inner">
        <div class="brand-logo"><span class="logo-mark">信<span class="santa-hat"></span></span><span>银行信贷额度管控平台<small>CREDIT QUOTA CONTROL</small></span></div>
        <div class="xmas-greeting">🎄 圣诞快乐 · MERRY CHRISTMAS</div>
        <h1>把控每一寸<br />授信风险</h1>
        <p>全行授信额度统一管控 · 实时占用监控 · 智能风险预警</p>
        <div class="brand-stats">
          <div><b>1,245</b><span>在管客户</span></div>
          <div><b>¥8.6亿</b><span>授信总额</span></div>
          <div><b>99.9%</b><span>系统可用性</span></div>
        </div>
        <div class="xmas-note">
          <span class="xmas-tree" aria-hidden="true">🎄</span>
          <div>
            <b>距圣诞节还有 {{ daysUntilChristmas }} 天</b>
            <span>愿新的一年授信平稳、风险可控</span>
          </div>
        </div>
        <div class="brand-foot">© 2026 信贷管理部 · 内部系统，仅限授权访问</div>
      </div>
    </div>
    <div class="login-panel">
      <div class="login-card">
        <div class="xmas-ribbon" aria-hidden="true"></div>
        <div class="login-header">
          <div class="login-badge">SECURE ACCESS</div>
          <div class="xmas-chip">🎄 圣诞快乐 · 距圣诞节 {{ daysUntilChristmas }} 天</div>
          <h2>登录工作台</h2>
          <p>请使用行员账号登录，首次登录请联系管理员开通权限</p>
        </div>
        <el-form
          ref="loginFormRef"
          :model="loginForm"
          :rules="loginRules"
          class="login-form"
          @keyup.enter="handleLogin"
        >
          <el-form-item prop="username">
            <el-input
              v-model="loginForm.username"
              :placeholder="$t('message.login.username')"
              size="large"
              prefix-icon="User"
            />
          </el-form-item>
          <el-form-item prop="password">
            <el-input
              v-model="loginForm.password"
              :placeholder="$t('message.login.password')"
              size="large"
              type="password"
              show-password
              prefix-icon="Lock"
            />
          </el-form-item>
          <div class="login-options">
            <el-checkbox v-model="loginForm.remember">{{ $t('message.login.remember') }}</el-checkbox>
            <el-link type="primary" href="#">{{ $t('message.login.forgotPassword') }}</el-link>
          </div>
          <el-form-item>
            <el-button
              type="primary"
              size="large"
              :loading="loading"
              @click="handleLogin"
              class="login-button"
            >
              {{ $t('message.login.loginButton') }}
            </el-button>
          </el-form-item>
        </el-form>
        <div class="login-footer">
          <span>遇到登录问题？</span>
          <el-link type="primary" :underline="false" href="#">联系管理员</el-link>
        </div>
      </div>
    </div>
  </div>
</template>

<script>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useStore } from 'vuex'
import { ElMessage } from 'element-plus'

export default {
  name: 'Login',
  setup() {
    const router = useRouter()
    const route = useRoute()
    const store = useStore()
    const loginForm = reactive({
      username: '',
      password: '',
      remember: false
    })
    const loginRules = {
      username: [
        { required: true, message: '请输入用户名', trigger: 'blur' },
        { min: 3, max: 20, message: '长度在3到20个字符', trigger: 'blur' }
      ],
      password: [
        { required: true, message: '请输入密码', trigger: 'blur' },
        { min: 6, message: '密码长度不能少于6位', trigger: 'blur' }
      ]
    }
    const loading = ref(false)
    const loginFormRef = ref(null)
    // 距圣诞节天数：今年 12 月 25 日已过则算明年
    const daysUntilChristmas = computed(() => {
      const now = new Date()
      let christmas = new Date(now.getFullYear(), 11, 25)
      if (now > christmas) christmas = new Date(now.getFullYear() + 1, 11, 25)
      return Math.ceil((christmas - now) / 86400000)
    })
    const handleLogin = async () => {
      if (!loginFormRef.value) return
      const valid = await loginFormRef.value.validate().catch(() => false)
      if (!valid) return
      loading.value = true
      try {
        const result = await store.dispatch('login', {
          username: loginForm.username,
          password: loginForm.password
        })
        if (result.success) {
          ElMessage.success('登录成功')
          if (loginForm.remember) {
            localStorage.setItem('username', loginForm.username)
          }
          const redirect = route.query.redirect
          router.push(typeof redirect === 'string' && redirect.startsWith('/') ? redirect : '/dashboard')
        } else {
          ElMessage.error(result.error || '登录失败')
        }
      } catch (error) {
        ElMessage.error(error.message || '登录失败')
      } finally {
        loading.value = false
      }
    }
    // 后台预加载仪表盘异步分包（含 ECharts），避免登录成功后首次跳转等待分包下载
    onMounted(() => {
      import('@/views/dashboard/Dashboard.vue').catch(() => {})
    })
    return {
      loginForm,
      loginRules,
      loading,
      loginFormRef,
      handleLogin,
      daysUntilChristmas
    }
  }
}
</script>

<style lang="scss" scoped>
.login-container {
  position: relative;
  display: flex;
  min-height: 100vh;
  background: var(--ld-paper-0);
  overflow: hidden;
}

// ── 圣诞飘雪：全屏覆盖，只装饰不拦截点击 ────────────────
.snowfall {
  position: absolute; inset: 0;
  overflow: hidden;
  pointer-events: none;
  z-index: 5;
  span {
    position: absolute; top: -8%;
    color: #fff;
    text-shadow: 0 0 6px rgba(255, 255, 255, 0.7);
    animation-name: snowfall;
    animation-timing-function: linear;
    animation-iteration-count: infinite;
  }
}
@keyframes snowfall {
  0% { transform: translateY(-5vh) translateX(0); }
  25% { transform: translateY(25vh) translateX(12px); }
  50% { transform: translateY(50vh) translateX(-8px); }
  75% { transform: translateY(75vh) translateX(10px); }
  100% { transform: translateY(105vh) translateX(0); }
}

// ── 圣诞彩灯：顶部一串，红金绿轮换闪烁 ──────────────────
.xmas-lights {
  position: absolute; top: 0; left: 0; right: 0;
  z-index: 6;
  display: flex; justify-content: space-evenly;
  padding: 12px 16px 0;
  pointer-events: none;
  &::before {
    content: ''; position: absolute; top: 10px; left: 0; right: 0;
    height: 2px; background: rgba(255, 255, 255, 0.22);
  }
  span {
    position: relative;
    width: 10px; height: 10px; border-radius: 50%;
    background: #ff5a5a;
    box-shadow: 0 0 10px 2px rgba(255, 90, 90, 0.7);
    animation: twinkle 1.4s ease-in-out infinite alternate;
  }
  span:nth-child(3n+1) { background: #ffd166; box-shadow: 0 0 10px 2px rgba(255, 209, 102, 0.7); }
  span:nth-child(3n+2) { background: #4ade80; box-shadow: 0 0 10px 2px rgba(74, 222, 128, 0.7); }
}
@keyframes twinkle {
  from { opacity: 0.35; transform: scale(0.85); }
  to { opacity: 1; transform: scale(1.15); }
}

// ── 品牌墙：深绿松木 + 藏青，圣诞但克制 ──────────────────
.brand-wall {
  position: relative;
  flex: 1;
  overflow: hidden;
  background: linear-gradient(155deg, #0e2f28 0%, #143d33 45%, #1b3553 100%);
  color: #fff;
  display: flex;
  align-items: center;
  padding: 56px 64px;
}
.brand-grid {
  position: absolute; inset: 0;
  background-image:
    linear-gradient(rgba(255,255,255,0.035) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255,255,255,0.035) 1px, transparent 1px);
  background-size: 44px 44px;
  mask-image: linear-gradient(135deg, #000 0%, transparent 75%);
  -webkit-mask-image: linear-gradient(135deg, #000 0%, transparent 75%);
  pointer-events: none;
}
.brand-inner { position: relative; max-width: 520px; width: 100%; }
.brand-logo {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.5px;
  margin-bottom: 48px;
  > span { display: flex; flex-direction: column; line-height: 1.25; }
  small { font-size: 8px; letter-spacing: 2px; color: #8fa6c0; font-weight: 400; margin-top: 3px; }
  .logo-mark {
    position: relative;
    width: 38px; height: 38px;
    border-radius: 7px;
    background: linear-gradient(135deg, #e8eff7 0%, #c6d8ec 100%);
    color: var(--ld-brand-900);
    display: flex; align-items: center; justify-content: center;
    font-size: 19px; font-weight: 700; font-family: 'STSong', 'SimSun', serif;
  }
  // 圣诞帽：扣在 logo 角上
  .santa-hat {
    position: absolute; top: -11px; right: -9px;
    width: 0; height: 0;
    border-left: 9px solid transparent;
    border-right: 9px solid transparent;
    border-bottom: 14px solid #d63030;
    transform: rotate(28deg);
    &::after {
      content: ''; position: absolute; top: -5px; right: -9px;
      width: 7px; height: 7px; border-radius: 50%;
      background: #fff; box-shadow: 0 0 0 1px rgba(0, 0, 0, 0.06);
    }
  }
}
.xmas-greeting {
  font-size: 12px; font-weight: 600; letter-spacing: 3px;
  color: #ffd166;
  margin-bottom: 16px;
}
.brand-wall h1 {
  font-size: 46px; line-height: 1.25; margin: 0 0 20px;
  font-weight: 650; letter-spacing: -0.02em;
}
.brand-wall p { font-size: 14px; color: #aebfd2; margin: 0 0 48px; letter-spacing: 0.3px; }
.brand-stats {
  display: flex; gap: 44px;
  padding-top: 28px;
  border-top: 1px solid rgba(255, 255, 255, 0.13);
  div { display: flex; flex-direction: column; gap: 6px; }
  b { font-size: 24px; font-weight: 600; font-variant-numeric: tabular-nums; }
  span { font-size: 11px; color: #8fa6c0; letter-spacing: 0.5px; }
}
.xmas-note {
  display: flex; align-items: center; gap: 12px;
  margin-top: 28px; padding: 14px 16px;
  background: rgba(255, 209, 102, 0.1);
  border: 1px solid rgba(255, 209, 102, 0.3);
  border-radius: 10px;
  .xmas-tree { font-size: 28px; line-height: 1; }
  div { display: flex; flex-direction: column; gap: 3px; }
  b { font-size: 13px; color: #ffd166; font-weight: 600; }
  span { font-size: 12px; color: #c8d6e2; }
}
.brand-foot {
  position: absolute; left: 0; bottom: -180px;
  font-size: 11px; color: #6f86a2;
}

// ── 登录面板 ──────────────────────────────────────────────
.login-panel {
  position: relative;
  z-index: 2;
  width: 500px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px;
  background: var(--ld-paper-50);
}
.login-card {
  position: relative;
  width: 100%;
  max-width: 380px;
  padding: 40px 36px 32px;
  background: var(--ld-paper-0);
  border: 1px solid var(--ld-paper-200);
  border-radius: 12px;
  box-shadow: var(--ld-shadow-3);
  overflow: hidden;
}
.xmas-ribbon {
  position: absolute; top: 0; left: 0; right: 0; height: 5px;
  background: linear-gradient(90deg, #c0392b 0 33%, #1e7a4c 33% 66%, #d4a017 66% 100%);
}
.login-header {
  margin-bottom: 32px;
  .login-badge {
    display: inline-block;
    font-size: 9px; letter-spacing: 2px; font-weight: 600;
    color: var(--ld-brand-700);
    background: var(--ld-brand-50);
    padding: 4px 10px; border-radius: 4px;
    margin-bottom: 12px;
  }
  .xmas-chip {
    display: inline-block;
    font-size: 11px; font-weight: 600;
    color: #a83232;
    background: #fdf0f0;
    border: 1px solid #f3d2d2;
    padding: 4px 10px; border-radius: 999px;
    margin: 0 0 16px 8px;
  }
  h2 { margin: 0 0 8px; font-size: 24px; color: var(--ld-ink-900); font-weight: 650; }
  p { margin: 0; font-size: 12.5px; line-height: 1.6; color: var(--ld-ink-500); }
}
.login-options {
  display: flex; justify-content: space-between; align-items: center; margin-bottom: 24px;
}
.login-button { width: 100%; height: 44px; font-size: 15px; letter-spacing: 1px; }
.login-footer {
  text-align: center; margin-top: 24px; padding-top: 20px;
  border-top: 1px solid var(--ld-paper-200);
  font-size: 12px; color: var(--ld-ink-500);
  span { margin-right: 6px; }
}
:deep(.el-input__wrapper) { padding: 4px 14px; }

@media (max-width: 900px) {
  .brand-wall { display: none; }
  .login-panel { width: 100%; padding: 24px; }
  .xmas-chip { margin-left: 0 !important; }
}

@media (prefers-reduced-motion: reduce) {
  .snowfall span, .xmas-lights span { animation: none; }
}
</style>
