import { createApp } from 'vue'
import { createPinia } from 'pinia'
import router from './router'
import { ElButton, ElCheckbox, ElInput, ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/base/style/css'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/checkbox/style/css'
import 'element-plus/es/components/input/style/css'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import './style.css'
import App from './App.vue'
const app = createApp(App).use(createPinia()).use(router)
app.component('ElButton', ElButton)
app.component('ElCheckbox', ElCheckbox)
app.component('ElInput', ElInput)
app.component('ElOption', ElOption)
app.component('ElSelect', ElSelect)
app.mount('#app')
