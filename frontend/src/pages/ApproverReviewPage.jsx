import React, { useCallback, useEffect, useState } from 'react';
import { Link as RouterLink, useParams } from 'react-router-dom';
import {
  Alert,
  Box,
  Button,
  Chip,
  CircularProgress,
  Container,
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
  Divider,
  Grid,
  Paper,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import axiosClient, { extractApiError } from '../api/axiosClient';
import { useAuth } from '../context/AuthContext';
import DocumentTrackingTimeline from '../components/DocumentTrackingTimeline';
import StatusBadge from '../components/StatusBadge';

function formatBytes(bytes) {
  if (!bytes && bytes !== 0) return '';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

function formatDate(isoString) {
  if (!isoString) return '—';
  try {
    return new Date(isoString).toLocaleString();
  } catch {
    return isoString;
  }
}

export default function ApproverReviewPage() {
  const { taskId } = useParams();
  const { user } = useAuth();

  const [taskDetail, setTaskDetail] = useState(null);
  const [loading, setLoading] = useState(true);
  const [pageError, setPageError] = useState('');
  const [actionError, setActionError] = useState('');
  const [actionSuccess, setActionSuccess] = useState('');
  const [comments, setComments] = useState('');
  const [confirmAction, setConfirmAction] = useState(null); // 'approve' | 'reject' | null
  const [submittingAction, setSubmittingAction] = useState(false);

  const loadTaskDetail = useCallback(async () => {
    setLoading(true);
    setPageError('');
    try {
      const res = await axiosClient.get(`/approvals/${taskId}`);
      setTaskDetail(res.data);
    } catch (err) {
      setPageError(extractApiError(err, 'Unable to load approval task').message);
    } finally {
      setLoading(false);
    }
  }, [taskId]);

  useEffect(() => {
    loadTaskDetail();
  }, [loadTaskDetail]);

  const handleDownloadAttachment = async () => {
    const doc = taskDetail?.document;
    if (!doc) return;
    setActionError('');
    try {
      const res = await axiosClient.get(`/documents/${doc.id}/download`, {
        responseType: 'blob',
      });
      const blobUrl = window.URL.createObjectURL(new Blob([res.data]));
      const link = document.createElement('a');
      link.href = blobUrl;
      link.setAttribute('download', doc.originalFilename || `document-${doc.id}`);
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.URL.revokeObjectURL(blobUrl);
    } catch (err) {
      setActionError(extractApiError(err, 'Failed to download document attachment').message);
    }
  };

  const handleOpenApproveConfirm = () => {
    setActionError('');
    setActionSuccess('');
    setConfirmAction('approve');
  };

  const handleOpenRejectConfirm = () => {
    setActionError('');
    setActionSuccess('');
    if (!comments.trim()) {
      setActionError('A rejection comment is required when rejecting a document.');
      return;
    }
    setConfirmAction('reject');
  };

  const handleConfirmDecision = async () => {
    if (!confirmAction) return;
    setActionError('');
    setActionSuccess('');
    setSubmittingAction(true);
    try {
      if (confirmAction === 'approve') {
        await axiosClient.post(`/approvals/${taskId}/approve`, {
          comments: comments.trim() || null,
        });
        setConfirmAction(null);
        setActionSuccess('Approval recorded successfully.');
      } else {
        await axiosClient.post(`/approvals/${taskId}/reject`, {
          comments: comments.trim(),
        });
        setConfirmAction(null);
        setActionSuccess('Document rejected and workflow stopped.');
      }
      await loadTaskDetail();
    } catch (err) {
      setConfirmAction(null);
      setActionError(
        extractApiError(
          err,
          confirmAction === 'approve'
            ? 'Failed to approve document'
            : 'Failed to reject document'
        ).message
      );
    } finally {
      setSubmittingAction(false);
    }
  };

  const doc = taskDetail?.document;
  const isPending = taskDetail?.status === 'PENDING';
  const mustChangePassword = Boolean(user?.mustChangePassword);

  return (
    <Container maxWidth="md" sx={{ py: 4 }}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        justifyContent="space-between"
        alignItems={{ xs: 'flex-start', sm: 'center' }}
        spacing={1.5}
        sx={{ mb: 3 }}
      >
        <Typography variant="h4" component="h1" fontWeight={700}>
          Document Review
        </Typography>
        <Button variant="outlined" component={RouterLink} to="/approver">
          Back to Task Queue
        </Button>
      </Stack>

      {loading ? (
        <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }} data-testid="review-loading">
          <CircularProgress />
        </Box>
      ) : pageError ? (
        <Alert severity="error">{pageError}</Alert>
      ) : taskDetail && doc ? (
        <Stack spacing={3}>
          {actionSuccess && (
            <Alert severity="success" aria-live="polite">
              {actionSuccess}
            </Alert>
          )}
          {actionError && (
            <Alert severity="error" aria-live="polite">
              {actionError}
            </Alert>
          )}

          {/* Document Metadata & Attachment Card */}
          <Paper sx={{ p: 3 }} elevation={1}>
            <Stack
              direction={{ xs: 'column', sm: 'row' }}
              justifyContent="space-between"
              alignItems={{ xs: 'flex-start', sm: 'center' }}
              spacing={1.5}
              sx={{ mb: 2 }}
            >
              <Box>
                <Typography variant="h5" fontWeight={700}>
                  {doc.title}
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  Submitted by <strong>{doc.submittedByFullName}</strong> ({doc.submittedByEmail})
                  on {formatDate(doc.submittedAt)}
                </Typography>
              </Box>
              <Stack direction="row" spacing={1} flexWrap="wrap">
                <Chip
                  label={`Assigned Level ${taskDetail.stepOrder}`}
                  color="primary"
                  size="small"
                />
                <StatusBadge
                  status={taskDetail.status}
                  label={`Task: ${taskDetail.status}`}
                />
                <StatusBadge
                  status={doc.status}
                  label={`Doc: ${doc.status}`}
                  variant="outlined"
                />
              </Stack>
            </Stack>

            <Divider sx={{ my: 2 }} />

            <Grid container spacing={2}>
              <Grid item xs={12} sm={6}>
                <Typography variant="caption" color="text.secondary">
                  Document Type
                </Typography>
                <Typography variant="body1" fontWeight={600}>
                  {doc.documentTypeName || doc.documentTypeCode}
                </Typography>
              </Grid>
              <Grid item xs={12} sm={6}>
                <Typography variant="caption" color="text.secondary">
                  Attachment Details
                </Typography>
                <Stack direction="row" spacing={1.5} alignItems="center" flexWrap="wrap">
                  <Typography variant="body2" fontWeight={600}>
                    {doc.originalFilename} ({formatBytes(doc.fileSize)})
                  </Typography>
                  <Button size="small" variant="outlined" onClick={handleDownloadAttachment}>
                    Download File
                  </Button>
                </Stack>
              </Grid>
              {doc.description && (
                <Grid item xs={12}>
                  <Typography variant="caption" color="text.secondary">
                    Description
                  </Typography>
                  <Typography variant="body2" sx={{ mt: 0.5 }}>
                    {doc.description}
                  </Typography>
                </Grid>
              )}
            </Grid>
          </Paper>

          {/* Sequential Workflow Timeline & Previous Comments */}
          <Paper sx={{ p: 3 }} elevation={1}>
            <Typography variant="h6" fontWeight={600} sx={{ mb: 2 }}>
              Sequential Workflow Timeline &amp; Previous Comments
            </Typography>
            <DocumentTrackingTimeline document={doc} />
          </Paper>

          {/* Decision Controls (Connected to Real Backend APIs with Confirmation Dialogs) */}
          <Paper sx={{ p: 3 }} elevation={1}>
            <Typography variant="h6" fontWeight={600} sx={{ mb: 1.5 }}>
              Approval Decision (Level {taskDetail.stepOrder})
            </Typography>

            {mustChangePassword ? (
              <Alert severity="warning">
                You must update your initial password before performing approval or rejection
                actions.{' '}
                <Button component={RouterLink} to="/change-password" size="small" color="inherit">
                  Change Password
                </Button>
              </Alert>
            ) : isPending ? (
              <Stack spacing={2}>
                <TextField
                  label="Review Comments (Required if rejecting)"
                  value={comments}
                  onChange={(e) => setComments(e.target.value)}
                  multiline
                  rows={3}
                  fullWidth
                  disabled={submittingAction}
                />
                <Stack direction="row" spacing={2} justifyContent="flex-end">
                  <Button
                    variant="contained"
                    color="error"
                    onClick={handleOpenRejectConfirm}
                    disabled={submittingAction}
                  >
                    Reject Document
                  </Button>
                  <Button
                    variant="contained"
                    color="success"
                    onClick={handleOpenApproveConfirm}
                    disabled={submittingAction}
                  >
                    Approve Document
                  </Button>
                </Stack>
              </Stack>
            ) : (
              <Alert severity="info">
                This task has already been completed with status{' '}
                <strong>{taskDetail.status}</strong>
                {taskDetail.comments ? ` — "${taskDetail.comments}"` : ''}.
              </Alert>
            )}
          </Paper>
        </Stack>
      ) : null}

      {/* Approve / Reject Confirmation Dialog */}
      <Dialog
        open={Boolean(confirmAction)}
        onClose={() => !submittingAction && setConfirmAction(null)}
        maxWidth="xs"
        fullWidth
      >
        <DialogTitle>
          {confirmAction === 'approve' ? 'Confirm Approval?' : 'Confirm Rejection?'}
        </DialogTitle>
        <DialogContent>
          <DialogContentText>
            {confirmAction === 'approve' ? (
              <>
                Approve <strong>{doc?.title}</strong> at{' '}
                <strong>Level {taskDetail?.stepOrder}</strong>?
                {comments.trim()
                  ? ` Comment: "${comments.trim()}"`
                  : ' No review comment provided.'}
              </>
            ) : (
              <>
                Reject <strong>{doc?.title}</strong> at{' '}
                <strong>Level {taskDetail?.stepOrder}</strong>? This action stops the approval
                workflow and cancels any subsequent approval steps. Comment: &ldquo;
                {comments.trim()}&rdquo;
              </>
            )}
          </DialogContentText>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConfirmAction(null)} disabled={submittingAction}>
            Cancel
          </Button>
          <Button
            variant="contained"
            color={confirmAction === 'approve' ? 'success' : 'error'}
            onClick={handleConfirmDecision}
            disabled={submittingAction}
          >
            {submittingAction
              ? 'Submitting...'
              : confirmAction === 'approve'
              ? 'Confirm Approve'
              : 'Confirm Reject'}
          </Button>
        </DialogActions>
      </Dialog>
    </Container>
  );
}
