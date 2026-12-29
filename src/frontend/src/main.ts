import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { Alert, Avatar, Button, Card, Comment, Dropdown, Empty, Form, Input, Layout, List, Menu, Modal, Popconfirm, Select, Skeleton, Tag, Textarea, Checkbox } from '@arco-design/web-vue'
import '@arco-design/web-vue/es/alert/style/css'
import '@arco-design/web-vue/es/avatar/style/css'
import '@arco-design/web-vue/es/button/style/css'
import '@arco-design/web-vue/es/card/style/css'
import '@arco-design/web-vue/es/comment/style/css'
import '@arco-design/web-vue/es/dropdown/style/css'
import '@arco-design/web-vue/es/empty/style/css'
import '@arco-design/web-vue/es/form/style/css'
import '@arco-design/web-vue/es/input/style/css'
import '@arco-design/web-vue/es/layout/style/css'
import '@arco-design/web-vue/es/list/style/css'
import '@arco-design/web-vue/es/menu/style/css'
import '@arco-design/web-vue/es/modal/style/css'
import '@arco-design/web-vue/es/popconfirm/style/css'
import '@arco-design/web-vue/es/select/style/css'
import '@arco-design/web-vue/es/skeleton/style/css'
import '@arco-design/web-vue/es/tag/style/css'
import '@arco-design/web-vue/es/textarea/style/css'
import '@arco-design/web-vue/es/checkbox/style/css'
import router from './router'
import App from './App.vue'
import './style.css'

const app = createApp(App).use(createPinia()).use(router)
for (const component of [Alert, Avatar, Button, Card, Comment, Dropdown, Empty, Form, Input, Layout, List, Menu, Modal, Popconfirm, Select, Skeleton, Tag, Textarea, Checkbox]) {
  app.use(component)
}
app.mount('#app')
