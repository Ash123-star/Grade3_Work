<script setup lang="ts">
import {ref} from 'vue';
import MemberAmounts from './MemberAmounts.vue';
import OrderImportWorkbench from './OrderImportWorkbench.vue';
const emit=defineEmits<{accessLost:[message:string]}>();
const tabs={amounts:'会员金额',imports:'文件导入'};
const tab=ref<keyof typeof tabs>('amounts');
const revision=ref(0);
</script>
<template>
  <main class="workspace commerce">
    <section class="page-content">
      <header class="line"><h1>商城经营</h1>
        <nav class="segment" aria-label="商城经营">
          <button v-for="(label,key) in tabs" :key="key" :aria-pressed="tab===key" @click="tab=key">{{label}}</button>
        </nav>
      </header>
      <div v-show="tab==='amounts'"><MemberAmounts :revision="revision" @denied="emit('accessLost',$event)"/></div>
      <div v-show="tab==='imports'"><OrderImportWorkbench @confirmed="revision++" @denied="emit('accessLost',$event)"/></div>
    </section>
  </main>
</template>
<style scoped>
.commerce{min-height:100dvh;background:var(--bg-ambient),var(--bg-canvas)}
.commerce h1{font-size:25px}
</style>
