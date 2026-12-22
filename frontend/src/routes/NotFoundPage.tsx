import React from 'react';
import { Link } from 'react-router-dom';
import { Button } from '@/components/ui/Button';
import { BrandWordmark } from '@/components/layout/AppShell';

export function NotFoundPage() {
  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-[#F8F8F6] p-6 text-center">
      <BrandWordmark />
      <p className="mt-8 text-xs font-semibold tracking-widest text-[#F04438] uppercase">404 Not Found</p>
      <h1 className="mt-2 text-2xl font-bold tracking-tight text-[#171717]">Page not found</h1>
      <p className="mt-2 max-w-sm text-sm text-[#666666]">
        The route you requested does not exist in Tomato Live.
      </p>
      <Link to="/" className="mt-6">
        <Button>Return home</Button>
      </Link>
    </div>
  );
}
