const { pathname } = window.location;

if (pathname === '/crm' || pathname.startsWith('/crm/')) {
  void import('./crm/main');
} else if (pathname === '/hr' || pathname.startsWith('/hr/')) {
  void import('./hr/main');
} else if (pathname.startsWith('/admin/') || pathname === '/legacy') {
  void import('./legacy/main');
} else {
  void import('./console/main');
}
