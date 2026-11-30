<template>
  <div class="login-container">
    <div class="brand-wall">
      <div class="brand-grid"></div>
      <div class="brand-inner">
        <div class="brand-logo"><span class="logo-mark">信</span><span>银行信贷额度管控平台<small>CREDIT QUOTA CONTROL</small></span></div>
        <h1>把控每一寸<br />授信风险</h1>
        <p>全行授信额度统一管控 · 实时占用监控 · 智能风险预警</p>
        <div class="brand-stats">
          <div><b>1,245</b><span>在管客户</span></div>
          <div><b>¥8.6亿</b><span>授信总额</span></div>
          <div><b>99.9%</b><span>系统可用性</span></div>
        </div>
        <div class="brand-foot">© 2026 信贷管理部 · 内部系统，仅限授权访问</div>
      </div>
    </div>
    <div class="login-panel">
      <div class="login-card">
        <div class="login-header">
          <div class="login-badge">SECURE ACCESS</div>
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
import { ref, reactive } from 'vue'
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
    return {
      loginForm,
      loginRules,
      loading,
      loginFormRef,
      handleLogin
    }
  }
}
</script>

<style lang="scss" scoped>
.login-container {
  display: flex;
  min-height: 100vh;
  background: var(--ld-paper-0);
}

// ── 品牌墙：账簿式深蓝 + 网格纹理，克制不花哨 ──────────────
.brand-wall {
  position: relative;
  flex: 1;
  overflow: hidden;
  background: linear-gradient(155deg, #14283f 0%, #1b3553 55%, #224266 100%);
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
  margin-bottom: 64px;
  > span { display: flex; flex-direction: column; line-height: 1.25; }
  small { font-size: 8px; letter-spacing: 2px; color: #8fa6c0; font-weight: 400; margin-top: 3px; }
  .logo-mark {
    width: 38px; height: 38px;
    border-radius: 7px;
    background: linear-gradient(135deg, #e8eff7 0%, #c6d8ec 100%);
    color: var(--ld-brand-900);
    display: flex; align-items: center; justify-content: center;
    font-size: 19px; font-weight: 700; font-family: 'STSong', 'SimSun', serif;
  }
}
.brand-wall h1 {
  font-size: 46px; line-height: 1.25; margin: 0 0 20px;
  font-weight: 650; letter-spacing: -0.02em;
}
.brand-wall p { font-size: 14px; color: #aebfd2; margin: 0 0 56px; letter-spacing: 0.3px; }
.brand-stats {
  display: flex; gap: 44px;
  padding-top: 28px;
  border-top: 1px solid rgba(255, 255, 255, 0.13);
  div { display: flex; flex-direction: column; gap: 6px; }
  b { font-size: 24px; font-weight: 600; font-variant-numeric: tabular-nums; }
  span { font-size: 11px; color: #8fa6c0; letter-spacing: 0.5px; }
}
.brand-foot {
  position: absolute; left: 0; bottom: -180px;
  font-size: 11px; color: #6f86a2;
}

// ── 登录面板 ──────────────────────────────────────────────
.login-panel {
  width: 500px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px;
  background: var(--ld-paper-50);
}
.login-card {
  width: 100%;
  max-width: 380px;
  padding: 40px 36px 32px;
  background: var(--ld-paper-0);
  border: 1px solid var(--ld-paper-200);
  border-radius: 12px;
  box-shadow: var(--ld-shadow-3);
}
.login-header {
  margin-bottom: 32px;
  .login-badge {
    display: inline-block;
    font-size: 9px; letter-spacing: 2px; font-weight: 600;
    color: var(--ld-brand-700);
    background: var(--ld-brand-50);
    padding: 4px 10px; border-radius: 4px;
    margin-bottom: 16px;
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
}
</style>
