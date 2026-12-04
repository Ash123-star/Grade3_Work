<script setup lang="ts">
import {provide} from 'vue';import {useRoute} from 'vue-router';import {scopeKey,type Identity} from './api';
import Directory from './Directory.vue';import Detail from './Detail.vue';import Reviews from './Reviews.vue';import CustomerImport from './CustomerImport.vue';
const p=defineProps<{token:string;user:Identity}>(),emit=defineEmits<{denied:[message:string]}>();provide(scopeKey,{...p,denied:s=>emit('denied',s)});const route=useRoute();
</script>
<template><RouterLink v-if="user.role==='FOUNDER'&&route.name==='crm-list'" to="/crm/import">批量导入</RouterLink>
<Directory v-if="route.name==='crm-list'" :key="route.fullPath"/><Detail v-else-if="route.name==='crm-customer'" :key="route.fullPath" :id="String(route.params.customerId)"/><Reviews v-else-if="route.name==='crm-reviews'"/><CustomerImport v-else-if="route.name==='crm-import'&&user.role==='FOUNDER'"/><p v-else>页面不存在或未授权。</p></template>
