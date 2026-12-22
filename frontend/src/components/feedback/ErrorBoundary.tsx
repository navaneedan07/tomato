import React from 'react';

interface State {
  hasError: boolean;
  message: string;
}

export class ErrorBoundary extends React.Component<{ children: React.ReactNode }, State> {
  constructor(props: { children: React.ReactNode }) {
    super(props);
    this.state = { hasError: false, message: '' };
  }

  static getDerivedStateFromError(error: Error): State {
    return { hasError: true, message: error.message || 'Unexpected rendering error' };
  }

  render() {
    if (this.state.hasError) {
      return (
        <div className="flex min-h-screen items-center justify-center bg-[#F8F8F6] p-6">
          <div className="w-full max-w-md rounded-xl border border-[#E6E6E1] bg-white p-6 text-center shadow-sm">
            <h1 className="text-lg font-semibold text-[#171717]">Something went wrong</h1>
            <p className="mt-2 text-sm text-[#666666]">{this.state.message}</p>
            <button
              type="button"
              onClick={() => window.location.reload()}
              className="mt-5 rounded-lg bg-[#F04438] px-4 py-2 text-sm font-medium text-white hover:bg-[#C92A24] cursor-pointer"
            >
              Reload application
            </button>
          </div>
        </div>
      );
    }
    return this.props.children;
  }
}
