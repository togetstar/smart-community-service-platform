<script setup lang="ts">
import { ref } from 'vue'
import { Message } from '@arco-design/web-vue'
import { labels, reasons, write } from './api'
const props = defineProps<{ type: 'POST'|'COMMENT', id: string }>()
const open = ref(false)
const reason = ref('SPAM')
const detail = ref('')
async function submit() {
  try {
    const result = await write<{ duplicate?: boolean }>('/reports', {
      targetType: props.type, targetId: props.id, reason: reason.value, detail: detail.value,
    })
    Message.success(result.duplicate ? '已有待处理举报，请在我的举报中查看' : '举报已提交，可在我的举报中查看')
    detail.value = ''
    return true
  } catch (error) {
    Message.error((error as Error).message)
    return false
  }
}
</script>
<template>
  <a-button type="text" size="small" @click="open = true">举报</a-button>
  <a-modal v-model:visible="open" :title="'举报' + labels[type]" :on-before-ok="submit"
    :ok-button-props="{ disabled: reason === 'OTHER' && !detail.trim() }" ok-text="提交举报">
    <a-select v-model="reason" aria-label="举报原因">
      <a-option v-for="(label,key) in reasons" :key="key" :value="key">{{ label }}</a-option>
    </a-select>
    <a-textarea v-model="detail" :max-length="500" show-word-limit style="margin-top:16px"
      :placeholder="reason === 'OTHER' ? '请说明具体原因（必填）' : '补充说明（选填）'" />
  </a-modal>
</template>
