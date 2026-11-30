import React from 'react';
import { Chip } from '@mui/material';

const STATUS_COLOR_MAP = {
  APPROVED: 'success',
  ACTIVE: 'success',
  DOCUMENT_APPROVED: 'success',
  REJECTED: 'error',
  DOCUMENT_REJECTED: 'error',
  PENDING: 'warning',
  IN_REVIEW: 'warning',
  TASK_ASSIGNED: 'warning',
  WAITING: 'default',
  CANCELLED: 'default',
  INACTIVE: 'default',
};

export default function StatusBadge({
  status,
  label,
  size = 'small',
  variant = 'filled',
  sx,
  ...rest
}) {
  const normalized = String(status || '').toUpperCase();
  const color = STATUS_COLOR_MAP[normalized] || 'default';
  const displayLabel = label ?? status ?? 'UNKNOWN';

  return (
    <Chip
      label={displayLabel}
      color={color}
      size={size}
      variant={variant}
      aria-label={`Status: ${displayLabel}`}
      sx={sx}
      {...rest}
    />
  );
}
