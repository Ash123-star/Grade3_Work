import { createApp } from 'vue';
import { createPinia } from 'pinia';
import AdminApp from './management/AdminApp.vue';
import { router } from './router';

const app = createApp(AdminApp).use(createPinia()).use(router);
void router.isReady().then(() => app.mount('#app'));
