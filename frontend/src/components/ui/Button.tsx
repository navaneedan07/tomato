import React from 'react';
import { cn } from '@/lib/utils';

interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'primary' | 'secondary' | 'outline' | 'ghost' | 'danger' | 'success';
  size?: 'sm' | 'md' | 'lg';
  loading?: boolean;
}

export function Button({
  variant = 'primary',
  size = 'md',
  loading = false,
  disabled,
  className,
  children,
  ...props
}: ButtonProps) {
  const variants = {
    primary: 'bg-[#F04438] text-white hover:bg-[#C92A24] border border-transparent shadow-xs',
    secondary: 'bg-[#171717] text-white hover:bg-[#2E2E2E] border border-transparent',
    outline: 'bg-white text-[#171717] border border-[#E5E5E0] hover:bg-[#F8F8F6]',
    ghost: 'bg-transparent text-[#555555] hover:bg-[#EFEFEC] hover:text-[#171717] border border-transparent',
    danger: 'bg-[#DC3545] text-white hover:bg-[#B02A37] border border-transparent',
    success: 'bg-[#16A36A] text-white hover:bg-[#128556] border border-transparent',
  };

  const sizes = {
    sm: 'h-8 px-3 text-xs font-medium rounded-md gap-1.5',
    md: 'h-9 px-4 text-sm font-medium rounded-lg gap-2',
    lg: 'h-11 px-5 text-sm font-semibold rounded-lg gap-2',
  };

  return (
    <button
      disabled={disabled || loading}
      className={cn(
        'inline-flex items-center justify-center transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#F04438]/40 disabled:opacity-50 disabled:cursor-not-allowed cursor-pointer',
        variants[variant],
        sizes[size],
        className
      )}
      {...props}
    >
      {loading && (
        <span
          aria-hidden="true"
          className="h-3.5 w-3.5 animate-spin rounded-full border-2 border-current border-t-transparent"
        />
      )}
      {children}
    </button>
  );
}
