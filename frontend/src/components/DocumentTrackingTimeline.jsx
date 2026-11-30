import React from 'react';
import { Box, Divider, Paper, Stack, Typography } from '@mui/material';
import StatusBadge from './StatusBadge';

function formatTimestamp(iso) {
  if (!iso) return '—';
  try {
    return new Date(iso).toLocaleString();
  } catch {
    return iso;
  }
}

function stepStateLabel(req) {
  if (req.status === 'PENDING') return 'ASSIGNED (PENDING)';
  return req.status;
}

export default function DocumentTrackingTimeline({ document }) {
  if (!document) return null;

  const requests = document.approvalRequests || [];
  const history = document.history || [];

  return (
    <Stack spacing={2.5}>
      {/* Final / Current Document Status & Submitted Event */}
      <Paper variant="outlined" sx={{ p: 2 }}>
        <Stack
          direction={{ xs: 'column', sm: 'row' }}
          justifyContent="space-between"
          alignItems={{ xs: 'flex-start', sm: 'center' }}
          spacing={1}
        >
          <Box>
            <Typography variant="subtitle2" fontWeight={700}>
              Submitted Event
            </Typography>
            <Typography variant="body2">
              Submitted by <strong>{document.submittedByFullName}</strong> (
              {document.submittedByEmail})
            </Typography>
            <Typography variant="caption" color="text.secondary">
              Submitted at: {formatTimestamp(document.submittedAt)}
            </Typography>
          </Box>
          <StatusBadge
            status={document.status}
            label={`Final / Current Status: ${document.status}`}
            data-testid="tracking-document-status"
          />
        </Stack>
      </Paper>

      {/* Level 1 & Level 2 Sequential States */}
      <Box>
        <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 1.5 }}>
          Sequential Approval Levels
        </Typography>
        <Stack spacing={1.5}>
          {requests.map((req) => (
            <Paper key={req.id} variant="outlined" sx={{ p: 2 }}>
              <Stack
                direction={{ xs: 'column', sm: 'row' }}
                justifyContent="space-between"
                alignItems={{ xs: 'flex-start', sm: 'center' }}
                spacing={1}
              >
                <Box>
                  <Typography variant="body2" fontWeight={600}>
                    Level {req.stepOrder}: {req.approverFullName} ({req.approverEmail})
                  </Typography>
                  <Typography variant="caption" color="text.secondary" sx={{ display: 'block' }}>
                    {req.assignedAt ? `Assigned: ${formatTimestamp(req.assignedAt)}` : 'Not yet assigned'}
                    {req.actionAt ? ` • Acted: ${formatTimestamp(req.actionAt)}` : ''}
                  </Typography>
                  {req.comments && (
                    <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
                      Comment: {req.comments}
                    </Typography>
                  )}
                </Box>
                <StatusBadge
                  status={req.status}
                  label={stepStateLabel(req)}
                />
              </Stack>
            </Paper>
          ))}
        </Stack>
      </Box>

      <Divider />

      {/* Append-Only Audit History */}
      <Box>
        <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 1.5 }}>
          Approval Audit History
        </Typography>
        {history.length === 0 ? (
          <Typography variant="body2" color="text.secondary">
            No audit events recorded.
          </Typography>
        ) : (
          <Stack spacing={1.25}>
            {history.map((item) => (
              <Paper key={item.id} variant="outlined" sx={{ p: 1.5 }}>
                <Stack
                  direction={{ xs: 'column', sm: 'row' }}
                  justifyContent="space-between"
                  spacing={0.5}
                >
                  <Typography variant="body2">
                    <strong>{item.action}</strong> by {item.actionByFullName} ({item.actionByEmail})
                    {item.stepOrder ? ` — Level ${item.stepOrder}` : ''}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {formatTimestamp(item.actionAt)}
                  </Typography>
                </Stack>
                {item.comments && (
                  <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.5 }}>
                    {item.comments}
                  </Typography>
                )}
              </Paper>
            ))}
          </Stack>
        )}
      </Box>
    </Stack>
  );
}
