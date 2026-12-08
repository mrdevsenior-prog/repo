import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { AuditPage } from '@/features/audit/ui/AuditPage';
import '@/core/styles/global.css';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <AuditPage />
  </StrictMode>,
);
