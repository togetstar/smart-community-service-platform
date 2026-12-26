import { Modal } from '@arco-design/web-vue'

const features = {
  登录: '开通账号、登录和恢复访问',
  个人资料: '修改头像与昵称、退出登录',
  私信: '联系申请、私信会话与终止联系',
  通知: '站内消息和已读状态',
  跑腿大厅: '筛选、发布和接取校园跑腿任务',
  我的任务: '提交完成、确认、取消任务与反馈纠纷',
  我的举报: '查询举报记录和处理结果',
  举报: '提交违规内容和举报理由',
  我的宠物: '每日签到和宠物成长记录',
  社区规则: '社区行为规范与治理说明',
  隐私说明: '个人信息使用与保护说明',
  管理中心: '举报处理、板块管理、权限限制、匿名追溯与纠纷处理',
}

export function comingSoon(name: keyof typeof features) {
  Modal.info({ title: name, content: features[name] + '功能正在开发中。', okText: '知道了', width: 'min(400px, 90vw)' })
}
