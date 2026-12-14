import {createApp} from 'vue';
import {scopeKey} from '../../src/crm/api';
import ProfileEditor from '../../src/crm/ProfileEditor.vue';

// Exercise the retained editor without reintroducing a public CRM route.
const editor=createApp(ProfileEditor);
editor.provide(scopeKey,{
  user:{id:'founder',name:'创始人',role:'FOUNDER',status:'ACTIVE',must_change_password:false},
  token:'fixture',denied:message=>{throw new Error(message)},
});
editor.mount(document.body.appendChild(document.createElement('div')));
