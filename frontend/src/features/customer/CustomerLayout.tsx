import React from 'react';
import { Outlet } from 'react-router-dom';
import { Home, MessageSquareText } from 'lucide-react';
import { AppShell, type NavItem } from '@/components/layout/AppShell';

const NAV_ITEMS: NavItem[] = [
  { to: '/customer', label: 'My Orders', icon: <Home className="h-4 w-4" />, end: true },
  { to: '/customer/support', label: 'AI Support', icon: <MessageSquareText className="h-4 w-4" /> },
];

export function CustomerLayout() {
  return (
    <AppShell navItems={NAV_ITEMS} title="Customer Workspace">
      <Outlet />
    </AppShell>
  );
}
