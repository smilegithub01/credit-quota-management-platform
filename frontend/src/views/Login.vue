<template>
  <div class="login-container">
    <div class="brand-wall">
      <div class="brand-grid" aria-hidden="true"></div>
      <div class="brand-inner">
        <div class="brand-logo">
          <span class="logo-mark">信</span>
          <span>
            银行信贷额度管控平台
            <small>CREDIT QUOTA CONTROL</small>
          </span>
        </div>

        <div class="brand-body">
          <div class="brand-kicker">UNIFIED QUOTA MANAGEMENT SYSTEM</div>
          <h1>把控每一寸<br />授信风险</h1>
          <p>授信批复要素的权威承接方与额度占用的实时管控中枢</p>

          <div class="brand-pillars">
            <div class="pillar-item">
              <b>批复要素承接</b>
              <span>集团 / 客户 / 产品多层额度与期限口径统一管理</span>
            </div>
            <div class="pillar-item">
              <b>实时敞口管控</b>
              <span>严格区分低风险缓释抵扣与一般担保备注</span>
            </div>
            <div class="pillar-item">
              <b>业务前预检试算</b>
              <span>无副作用试算与规则判定，放款不超额</span>
            </div>
          </div>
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
import { ref, reactive, onMounted } from 'vue'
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

    // 后台预加载仪表盘异步分包（含 ECharts），避免登录成功后首次跳转等待分包下载
    onMounted(() => {
      import('@/views/dashboard/Dashboard.vue').catch(() => {})
    })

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
  position: relative;
  display: flex;
  min-height: 100vh;
  background: var(--bg, #F7F8FA);
  overflow: hidden;
}

.brand-wall {
  position: relative;
  flex: 1;
  overflow: hidden;
  background: var(--surface-sunken, #F8FAFC);
  border-right: 1px solid var(--border, #E5E8EE);
  color: var(--text, #0B1221);
  display: flex;
  padding: 48px 64px;
}

.brand-grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(37, 99, 235, 0.045) 1px, transparent 1px),
    linear-gradient(90deg, rgba(37, 99, 235, 0.045) 1px, transparent 1px);
  background-size: 40px 40px;
  mask-image: linear-gradient(135deg, #000 0%, transparent 78%);
  -webkit-mask-image: linear-gradient(135deg, #000 0%, transparent 78%);
  pointer-events: none;
}

.brand-inner {
  position: relative;
  max-width: 520px;
  width: 100%;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.brand-logo {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 15px;
  font-weight: 700;
  color: var(--text, #0B1221);
  letter-spacing: 0.3px;

  > span:last-child {
    display: flex;
    flex-direction: column;
    line-height: 1.25;
  }

  small {
    font-size: 8.5px;
    letter-spacing: 1.6px;
    color: #64748b;
    font-weight: 500;
    margin-top: 2px;
  }

  .logo-mark {
    width: 38px;
    height: 38px;
    border-radius: 9px;
    background: #2563eb;
    color: var(--on-solid, #FFFFFF);
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 18px;
    font-weight: 700;
    box-shadow: 0 4px 12px rgba(37, 99, 235, 0.22);
  }
}

.brand-body {
  padding: 24px 0;
}

.brand-kicker {
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 1.8px;
  color: #2563eb;
  margin-bottom: 14px;
}

.brand-wall h1 {
  font-size: 42px;
  line-height: 1.22;
  margin: 0 0 18px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--text, #0B1221);
}

.brand-wall p {
  font-size: 15px;
  line-height: 1.65;
  color: var(--muted, #5A6577);
  margin: 0 0 36px;
}

.brand-pillars {
  display: grid;
  grid-template-columns: 1fr;
  gap: 12px;
  padding-top: 24px;
  border-top: 1px solid #dbe4f0;
}

.pillar-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 12px 16px;
  background: rgba(255, 255, 255, 0.85);
  border: 1px solid var(--border, #E5E8EE);
  border-radius: 10px;

  b {
    font-size: 13.5px;
    font-weight: 600;
    color: var(--text, #0B1221);
  }

  span {
    font-size: 12.5px;
    color: #64748b;
  }
}

.brand-foot {
  font-size: 12px;
  color: #64748b;
}

.login-panel {
  position: relative;
  z-index: 2;
  width: 500px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px;
  background: var(--bg, #F7F8FA);
}

.login-card {
  position: relative;
  width: 100%;
  max-width: 390px;
  padding: 40px 36px 32px;
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  border-radius: 12px;
  box-shadow: 0 4px 20px rgba(15, 23, 42, 0.06);
}

.login-header {
  margin-bottom: 28px;

  .login-badge {
    display: inline-block;
    font-size: 10px;
    letter-spacing: 1.6px;
    font-weight: 600;
    color: #2563eb;
    background: #eff6ff;
    border: 1px solid #dbeafe;
    padding: 4px 10px;
    border-radius: 4px;
    margin-bottom: 14px;
  }

  h2 {
    margin: 0 0 8px;
    font-size: 24px;
    color: var(--text, #0B1221);
    font-weight: 700;
  }

  p {
    margin: 0;
    font-size: 13px;
    line-height: 1.6;
    color: #64748b;
  }
}

.login-options {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 24px;
}

.login-button {
  width: 100%;
  height: 44px;
  font-size: 15px;
  letter-spacing: 1px;
}

.login-footer {
  text-align: center;
  margin-top: 24px;
  padding-top: 20px;
  border-top: 1px solid var(--border, #E5E8EE);
  font-size: 12px;
  color: #64748b;

  span {
    margin-right: 6px;
  }
}

:deep(.el-input__wrapper) {
  padding: 4px 14px;
}

@media (max-width: 900px) {
  .brand-wall {
    display: none;
  }
  .login-panel {
    width: 100%;
    padding: 24px;
  }
}
</style>
