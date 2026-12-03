<script setup lang="ts">
import {provide} from 'vue';import {useRoute} from 'vue-router';import {scopeKey,type Identity} from './api';
import Directory from './Directory.vue';import Detail from './Detail.vue';import Reviews from './Reviews.vue';import CustomerImport from './CustomerImport.vue';
const p=defineProps<{token:string;user:Identity}>(),emit=defineEmits<{denied:[message:string]}>();provide(scopeKey,{...p,denied:s=>emit('denied',s)});const route=useRoute();
</script>
<template><nav class="crm-actions workspace-nav"><RouterLink to="/crm">{{user.role==='FOUNDER'?'客户目录':'我跟踪的客户'}}</RouterLink><RouterLink to="/crm/reviews">修改审核</RouterLink><RouterLink v-if="user.role==='FOUNDER'" to="/crm/import">批量导入</RouterLink><template v-if="user.role==='ADMIN'"><a href="/">管理后台</a><a href="/commerce">商城经营</a></template></nav>
<Directory v-if="route.name==='crm-list'" :key="route.fullPath"/><Detail v-else-if="route.name==='crm-customer'" :key="route.fullPath" :id="String(route.params.customerId)"/><Reviews v-else-if="route.name==='crm-reviews'"/><CustomerImport v-else-if="route.name==='crm-import'&&user.role==='FOUNDER'"/><p v-else>页面不存在或未授权。</p></template>
