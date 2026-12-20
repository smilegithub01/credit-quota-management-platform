import { createApp } from 'vue'
import { initTheme } from './utils/theme'
import App from './App.vue'
import router from './router'
import store from './store'
import i18n from './i18n'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import './styles/index.scss'
import './styles/design-tokens.css'
import './styles/theme.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'

initTheme()

const app = createApp(App)
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}
app.use(router)
app.use(store)
app.use(i18n)
app.use(ElementPlus)
app.mount('#app')
