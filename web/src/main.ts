const { pathname } = window.location;

if (pathname.startsWith('/admin/') || pathname === '/legacy') {
  void import('./legacy/main');
} else {
  void import('./shell/main');
}
