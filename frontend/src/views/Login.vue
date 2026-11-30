<template>
  <div class="login-container">
    <div class="brand-wall">
      <div class="brand-inner">
        <div class="brand-logo"><span class="logo-mark">信</span>银行信贷额度管控平台</div>
        <h1>风险可控<br />价值创造</h1>
        <p>全行授信额度统一管控 · 实时监控 · 智能预警</p>
        <div class="brand-stats">
          <div><b>1,245</b><span>客户总数</span></div>
          <div><b>¥8.6亿</b><span>总额度</span></div>
          <div><b>99.9%</b><span>系统可用性</span></div>
        </div>
      </div>
    </div>
    <div class="login-panel">
      <el-card class="login-card" shadow="never">
        <div class="login-header">
          <h2>欢迎回来</h2>
          <p>请使用行员账号登录</p>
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
          <el-link href="#">{{ $t('message.login.register') }}</el-link>
        </div>
      </el-card>
    </div>
  </div>
</template>

<script>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { useStore } from 'vuex'
import { ElMessage } from 'element-plus'

export default {
  name: 'Login',
  setup() {
    const router = useRouter()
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
          router.push({ path: '/dashboard' })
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
  background: #fff;
}
.brand-wall {
  flex: 1;
  background: linear-gradient(160deg, #003a9e 0%, #0052d9 55%, #165dff 100%);
  color: #fff;
  display: flex;
  align-items: center;
  padding: 48px;
  .brand-inner { max-width: 520px; }
  .brand-logo {
    display: flex;
    align-items: center;
    gap: 10px;
    font-size: 18px;
    font-weight: 600;
    margin-bottom: 48px;
    .logo-mark {
      width: 36px;
      height: 36px;
      border-radius: 6px;
      background: rgba(255, 255, 255, 0.16);
      display: flex;
      align-items: center;
      justify-content: center;
    }
  }
  h1 { font-size: 40px; line-height: 1.3; margin: 0 0 16px; font-weight: 600; }
  p { font-size: 15px; color: rgba(255, 255, 255, 0.8); margin: 0 0 48px; }
  .brand-stats {
    display: flex;
    gap: 40px;
    div { display: flex; flex-direction: column; gap: 4px; }
    b { font-size: 22px; }
    span { font-size: 12px; color: rgba(255, 255, 255, 0.7); }
  }
}
.login-panel {
  width: 480px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: #f4f7fc;
  .login-card {
    width: 100%;
    max-width: 380px;
    border: 1px solid #e5e6eb;
    border-radius: 6px;
    padding: 8px;
    .login-header {
      margin-bottom: 28px;
      h2 { margin: 0 0 6px; font-size: 22px; color: #1d2129; }
      p { margin: 0; font-size: 14px; color: #86909c; }
    }
    .login-options {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 20px;
    }
    .login-button { width: 100%; height: 44px; font-size: 16px; }
    .login-footer { text-align: center; margin-top: 16px; }
  }
}
@media (max-width: 768px) {
  .brand-wall { display: none; }
  .login-panel { width: 100%; }
}
</style>
