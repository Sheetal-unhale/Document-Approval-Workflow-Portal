import React, { useCallback, useEffect, useState } from 'react';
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
  Grid,
  Paper,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import axiosClient, { extractApiError } from '../api/axiosClient';
import AdminDocumentTypesWorkflowSection from '../components/AdminDocumentTypesWorkflowSection';
import DocumentTrackingTimeline from '../components/DocumentTrackingTimeline';
import StatusBadge from '../components/StatusBadge';

const PASSWORD_REGEX = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,100}$/;

function MetricCard({ label, value, color = 'primary.main', testId }) {
  return (
    <Paper sx={{ p: 2.5, height: '100%' }} elevation={1}>
      <Typography variant="body2" color="text.secondary" gutterBottom>
        {label}
      </Typography>
      <Typography variant="h4" fontWeight={700} sx={{ color }} data-testid={testId}>
        {value}
      </Typography>
    </Paper>
  );
}

export default function AdminDashboardPage() {
  const [dashboard, setDashboard] = useState(null);
  const [approvers, setApprovers] = useState([]);
  const [documentTypes, setDocumentTypes] = useState([]);
  const [loading, setLoading] = useState(true);
  const [pageError, setPageError] = useState('');
  const [successMessage, setSuccessMessage] = useState('');

  // Create Approver Dialog State
  const [createOpen, setCreateOpen] = useState(false);
  const [createForm, setCreateForm] = useState({ fullName: '', email: '', password: '' });
  const [createError, setCreateError] = useState('');
  const [createSubmitting, setCreateSubmitting] = useState(false);

  // Edit Approver Profile Dialog State
  const [editTarget, setEditTarget] = useState(null);
  const [editForm, setEditForm] = useState({ fullName: '', email: '' });
  const [editError, setEditError] = useState('');
  const [editSubmitting, setEditSubmitting] = useState(false);

  // Activate / Deactivate Confirmation Dialog State
  const [statusTarget, setStatusTarget] = useState(null);
  const [statusSubmitting, setStatusSubmitting] = useState(false);

  // Reset Initial Password Dialog State
  const [resetTarget, setResetTarget] = useState(null);
  const [resetPasswordValue, setResetPasswordValue] = useState('');
  const [resetError, setResetError] = useState('');
  const [resetSubmitting, setResetSubmitting] = useState(false);

  // Admin Document Complete History Modal State
  const [historyDoc, setHistoryDoc] = useState(null);
  const [historyModalOpen, setHistoryModalOpen] = useState(false);
  const [historyLoading, setHistoryLoading] = useState(false);

  const handleOpenAdminDocHistory = async (docId) => {
    setHistoryModalOpen(true);
    setHistoryLoading(true);
    setHistoryDoc(null);
    try {
      const res = await axiosClient.get(`/admin/documents/${docId}`);
      setHistoryDoc(res.data);
    } catch (err) {
      setPageError(extractApiError(err, 'Failed to load document history').message);
      setHistoryModalOpen(false);
    } finally {
      setHistoryLoading(false);
    }
  };

  const loadAdminData = useCallback(async () => {
    setLoading(true);
    setPageError('');
    try {
      const [dashRes, appRes, dtRes] = await Promise.all([
        axiosClient.get('/admin/dashboard'),
        axiosClient.get('/admin/approvers'),
        axiosClient.get('/admin/document-types'),
      ]);
      setDashboard(dashRes.data);
      setApprovers(appRes.data || []);
      setDocumentTypes(dtRes.data || []);
    } catch (err) {
      const parsed = extractApiError(err, 'Failed to load Admin dashboard data');
      setPageError(parsed.message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadAdminData();
  }, [loadAdminData]);

  // Create Approver Handlers
  const handleOpenCreate = () => {
    setCreateForm({ fullName: '', email: '', password: '' });
    setCreateError('');
    setCreateOpen(true);
  };

  const handleCreateSubmit = async (e) => {
    e.preventDefault();
    setCreateError('');
    setSuccessMessage('');

    if (!createForm.fullName.trim() || !createForm.email.trim() || !createForm.password) {
      setCreateError('Full name, email, and initial password are required');
      return;
    }
    if (!PASSWORD_REGEX.test(createForm.password)) {
      setCreateError(
        'Initial password must be at least 8 characters and include uppercase, lowercase, and a number'
      );
      return;
    }

    setCreateSubmitting(true);
    try {
      await axiosClient.post('/admin/approvers', {
        fullName: createForm.fullName.trim(),
        email: createForm.email.trim(),
        password: createForm.password,
        mustChangePassword: true,
      });
      setCreateOpen(false);
      setSuccessMessage(`Approver account created for ${createForm.email.trim()}`);
      await loadAdminData();
    } catch (err) {
      setCreateError(extractApiError(err, 'Failed to create approver').message);
    } finally {
      setCreateSubmitting(false);
    }
  };

  // Edit Approver Profile Handlers
  const handleOpenEdit = (approver) => {
    setEditTarget(approver);
    setEditForm({ fullName: approver.fullName, email: approver.email });
    setEditError('');
  };

  const handleEditSubmit = async (e) => {
    e.preventDefault();
    if (!editTarget) return;
    setEditError('');
    setSuccessMessage('');

    if (!editForm.fullName.trim() || !editForm.email.trim()) {
      setEditError('Full name and email are required');
      return;
    }

    setEditSubmitting(true);
    try {
      await axiosClient.put(`/admin/approvers/${editTarget.id}`, {
        fullName: editForm.fullName.trim(),
        email: editForm.email.trim(),
      });
      setEditTarget(null);
      setSuccessMessage('Approver profile updated successfully');
      await loadAdminData();
    } catch (err) {
      setEditError(extractApiError(err, 'Failed to update approver profile').message);
    } finally {
      setEditSubmitting(false);
    }
  };

  // Activate / Deactivate Handlers
  const handleConfirmStatusToggle = async () => {
    if (!statusTarget) return;
    setStatusSubmitting(true);
    setPageError('');
    setSuccessMessage('');
    try {
      const nextActive = !statusTarget.active;
      await axiosClient.patch(`/admin/approvers/${statusTarget.id}/status`, {
        active: nextActive,
      });
      setStatusTarget(null);
      setSuccessMessage(
        `Approver ${statusTarget.email} has been ${nextActive ? 'activated' : 'deactivated'}`
      );
      await loadAdminData();
    } catch (err) {
      setPageError(extractApiError(err, 'Failed to update approver status').message);
      setStatusTarget(null);
    } finally {
      setStatusSubmitting(false);
    }
  };

  // Reset Initial Password Handlers
  const handleOpenResetPassword = (approver) => {
    setResetTarget(approver);
    setResetPasswordValue('');
    setResetError('');
  };

  const handleResetPasswordSubmit = async (e) => {
    e.preventDefault();
    if (!resetTarget) return;
    setResetError('');
    setSuccessMessage('');

    if (!PASSWORD_REGEX.test(resetPasswordValue)) {
      setResetError(
        'Temporary password must be at least 8 characters and include uppercase, lowercase, and a number'
      );
      return;
    }

    setResetSubmitting(true);
    try {
      await axiosClient.post(`/admin/approvers/${resetTarget.id}/reset-password`, {
        newTemporaryPassword: resetPasswordValue,
      });
      setResetTarget(null);
      setSuccessMessage(
        `Temporary password reset for ${resetTarget.email}. Password change required at next login.`
      );
      await loadAdminData();
    } catch (err) {
      setResetError(extractApiError(err, 'Failed to reset approver password').message);
    } finally {
      setResetSubmitting(false);
    }
  };

  return (
    <Container maxWidth="lg" sx={{ py: 4 }}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        justifyContent="space-between"
        alignItems={{ xs: 'flex-start', sm: 'center' }}
        spacing={2}
        sx={{ mb: 3 }}
      >
        <Box>
          <Typography variant="h4" component="h1" fontWeight={700}>
            Administrator Console
          </Typography>
          <Typography variant="body2" color="text.secondary">
            System metrics, recent document submissions, and approver lifecycle management.
          </Typography>
        </Box>
        <Stack direction="row" spacing={1.5}>
          <Button variant="outlined" onClick={loadAdminData} disabled={loading}>
            Refresh
          </Button>
          <Button variant="contained" onClick={handleOpenCreate}>
            Create Approver
          </Button>
        </Stack>
      </Stack>

      {pageError && (
        <Alert severity="error" sx={{ mb: 3 }} onClose={() => setPageError('')}>
          {pageError}
        </Alert>
      )}

      {successMessage && (
        <Alert severity="success" sx={{ mb: 3 }} onClose={() => setSuccessMessage('')}>
          {successMessage}
        </Alert>
      )}

      {loading ? (
        <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }} data-testid="admin-loading">
          <CircularProgress />
        </Box>
      ) : (
        <>
          {/* Dashboard Summary KPI Cards */}
          <Grid container spacing={2.5} sx={{ mb: 4 }}>
            <Grid item xs={12} sm={6} md={2}>
              <MetricCard
                label="Total Submitters"
                value={dashboard?.totalSubmitters ?? 0}
                testId="metric-total-submitters"
              />
            </Grid>
            <Grid item xs={12} sm={6} md={2}>
              <MetricCard
                label="Active Approvers"
                value={dashboard?.activeApprovers ?? 0}
                color="secondary.main"
                testId="metric-active-approvers"
              />
            </Grid>
            <Grid item xs={12} sm={6} md={2}>
              <MetricCard
                label="Total Documents"
                value={dashboard?.totalDocuments ?? 0}
                testId="metric-total-documents"
              />
            </Grid>
            <Grid item xs={12} sm={6} md={2}>
              <MetricCard
                label="Pending Documents"
                value={dashboard?.pendingDocuments ?? 0}
                color="warning.main"
                testId="metric-pending-documents"
              />
            </Grid>
            <Grid item xs={12} sm={6} md={2}>
              <MetricCard
                label="Approved Documents"
                value={dashboard?.approvedDocuments ?? 0}
                color="success.main"
                testId="metric-approved-documents"
              />
            </Grid>
            <Grid item xs={12} sm={6} md={2}>
              <MetricCard
                label="Rejected Documents"
                value={dashboard?.rejectedDocuments ?? 0}
                color="error.main"
                testId="metric-rejected-documents"
              />
            </Grid>
          </Grid>

          {/* Document Types & Sequential Approval Workflows */}
          <AdminDocumentTypesWorkflowSection
            documentTypes={documentTypes}
            approvers={approvers}
            onRefresh={loadAdminData}
            onSuccess={(msg) => setSuccessMessage(msg)}
            onError={(msg) => setPageError(msg)}
          />

          {/* Approver Management Table */}
          <Paper id="approvers" sx={{ p: 3, mb: 4 }} elevation={1}>
            <Stack
              direction="row"
              justifyContent="space-between"
              alignItems="center"
              sx={{ mb: 2 }}
            >
              <Typography variant="h6" fontWeight={600}>
                Approver Accounts ({approvers.length})
              </Typography>
            </Stack>

            {approvers.length === 0 ? (
              <Alert severity="info">
                No approver accounts provisioned yet. Click &ldquo;Create Approver&rdquo; to add an
                approver.
              </Alert>
            ) : (
              <TableContainer>
                <Table size="small">
                  <TableHead>
                    <TableRow>
                      <TableCell>Full Name</TableCell>
                      <TableCell>Email</TableCell>
                      <TableCell>Assigned Workflow Roles</TableCell>
                      <TableCell>Account Status</TableCell>
                      <TableCell>Password Policy</TableCell>
                      <TableCell align="right">Actions</TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {approvers.map((app) => (
                      <TableRow key={app.id}>
                        <TableCell sx={{ fontWeight: 600 }}>{app.fullName}</TableCell>
                        <TableCell>{app.email}</TableCell>
                        <TableCell>
                          {app.assignedWorkflowRoles && app.assignedWorkflowRoles.length > 0 ? (
                            <Stack direction="row" spacing={0.5} flexWrap="wrap">
                              {app.assignedWorkflowRoles.map((roleLabel) => (
                                <Chip
                                  key={roleLabel}
                                  label={roleLabel}
                                  size="small"
                                  color="primary"
                                  variant="outlined"
                                />
                              ))}
                            </Stack>
                          ) : (
                            <Typography variant="caption" color="text.secondary">
                              Unassigned
                            </Typography>
                          )}
                        </TableCell>
                        <TableCell>
                          <StatusBadge
                            status={app.active ? 'ACTIVE' : 'INACTIVE'}
                            label={app.active ? 'Active' : 'Inactive'}
                          />
                        </TableCell>
                        <TableCell>
                          <Chip
                            label={
                              app.mustChangePassword ? 'Must Change at Login' : 'Password Updated'
                            }
                            color={app.mustChangePassword ? 'warning' : 'default'}
                            size="small"
                            variant="outlined"
                          />
                        </TableCell>
                        <TableCell align="right">
                          <Stack direction="row" spacing={1} justifyContent="flex-end">
                            <Button
                              size="small"
                              variant="outlined"
                              onClick={() => handleOpenEdit(app)}
                            >
                              Edit
                            </Button>
                            <Button
                              size="small"
                              variant="outlined"
                              color="warning"
                              onClick={() => handleOpenResetPassword(app)}
                            >
                              Reset Password
                            </Button>
                            <Button
                              size="small"
                              variant="outlined"
                              color={app.active ? 'error' : 'success'}
                              onClick={() => setStatusTarget(app)}
                            >
                              {app.active ? 'Deactivate' : 'Activate'}
                            </Button>
                          </Stack>
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </TableContainer>
            )}
          </Paper>

          {/* Recent Submissions Table */}
          <Paper id="submissions" sx={{ p: 3 }} elevation={1}>
            <Typography variant="h6" fontWeight={600} sx={{ mb: 2 }}>
              Recent Submissions
            </Typography>

            {!dashboard?.recentSubmissions || dashboard.recentSubmissions.length === 0 ? (
              <Alert severity="info">No documents have been submitted yet.</Alert>
            ) : (
              <TableContainer>
                <Table size="small">
                  <TableHead>
                    <TableRow>
                      <TableCell>ID</TableCell>
                      <TableCell>Title</TableCell>
                      <TableCell>Document Type</TableCell>
                      <TableCell>Submitted By</TableCell>
                      <TableCell>Status</TableCell>
                      <TableCell align="right">History</TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {dashboard.recentSubmissions.map((doc) => (
                      <TableRow key={doc.id}>
                        <TableCell>#{doc.id}</TableCell>
                        <TableCell sx={{ fontWeight: 600 }}>{doc.title}</TableCell>
                        <TableCell>
                          <Chip label={doc.documentTypeCode} size="small" variant="outlined" />
                        </TableCell>
                        <TableCell>
                          {doc.submittedByFullName} ({doc.submittedByEmail})
                        </TableCell>
                        <TableCell>
                          <StatusBadge status={doc.status} />
                        </TableCell>
                        <TableCell align="right">
                          <Button
                            size="small"
                            variant="outlined"
                            onClick={() => handleOpenAdminDocHistory(doc.id)}
                          >
                            View History
                          </Button>
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </TableContainer>
            )}
          </Paper>
        </>
      )}

      {/* Create Approver Modal */}
      <Dialog open={createOpen} onClose={() => setCreateOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>Create Approver Account</DialogTitle>
        <Box component="form" onSubmit={handleCreateSubmit} noValidate>
          <DialogContent>
            <DialogContentText sx={{ mb: 2 }}>
              Provision a new APPROVER account with unique initial credentials. The approver will be
              required to change their password at first login.
            </DialogContentText>
            {createError && (
              <Alert severity="error" sx={{ mb: 2 }}>
                {createError}
              </Alert>
            )}
            <Stack spacing={2}>
              <TextField
                label="Approver Full Name"
                value={createForm.fullName}
                onChange={(e) => setCreateForm({ ...createForm, fullName: e.target.value })}
                required
                fullWidth
              />
              <TextField
                label="Approver Email"
                type="email"
                value={createForm.email}
                onChange={(e) => setCreateForm({ ...createForm, email: e.target.value })}
                required
                fullWidth
              />
              <TextField
                label="Initial Temporary Password"
                type="password"
                value={createForm.password}
                onChange={(e) => setCreateForm({ ...createForm, password: e.target.value })}
                required
                fullWidth
                helperText="Min 8 chars with uppercase, lowercase, and digit"
              />
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setCreateOpen(false)}>Cancel</Button>
            <Button type="submit" variant="contained" disabled={createSubmitting}>
              {createSubmitting ? 'Creating...' : 'Create Account'}
            </Button>
          </DialogActions>
        </Box>
      </Dialog>

      {/* Edit Approver Profile Modal */}
      <Dialog open={Boolean(editTarget)} onClose={() => setEditTarget(null)} maxWidth="xs" fullWidth>
        <DialogTitle>Edit Approver Profile</DialogTitle>
        <Box component="form" onSubmit={handleEditSubmit} noValidate>
          <DialogContent>
            {editError && (
              <Alert severity="error" sx={{ mb: 2 }}>
                {editError}
              </Alert>
            )}
            <Stack spacing={2} sx={{ mt: 1 }}>
              <TextField
                label="Full Name"
                value={editForm.fullName}
                onChange={(e) => setEditForm({ ...editForm, fullName: e.target.value })}
                required
                fullWidth
              />
              <TextField
                label="Email Address"
                type="email"
                value={editForm.email}
                onChange={(e) => setEditForm({ ...editForm, email: e.target.value })}
                required
                fullWidth
              />
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setEditTarget(null)}>Cancel</Button>
            <Button type="submit" variant="contained" disabled={editSubmitting}>
              {editSubmitting ? 'Saving...' : 'Save Changes'}
            </Button>
          </DialogActions>
        </Box>
      </Dialog>

      {/* Activate / Deactivate Confirmation Modal */}
      <Dialog
        open={Boolean(statusTarget)}
        onClose={() => setStatusTarget(null)}
        maxWidth="xs"
        fullWidth
      >
        <DialogTitle>
          {statusTarget?.active ? 'Deactivate Approver Account?' : 'Activate Approver Account?'}
        </DialogTitle>
        <DialogContent>
          <DialogContentText>
            Are you sure you want to {statusTarget?.active ? 'deactivate' : 'activate'}{' '}
            <strong>{statusTarget?.fullName}</strong> ({statusTarget?.email})?
          </DialogContentText>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setStatusTarget(null)}>Cancel</Button>
          <Button
            variant="contained"
            color={statusTarget?.active ? 'error' : 'success'}
            onClick={handleConfirmStatusToggle}
            disabled={statusSubmitting}
          >
            Confirm
          </Button>
        </DialogActions>
      </Dialog>

      {/* Reset Initial Password Modal */}
      <Dialog
        open={Boolean(resetTarget)}
        onClose={() => setResetTarget(null)}
        maxWidth="xs"
        fullWidth
      >
        <DialogTitle>Reset Approver Password</DialogTitle>
        <Box component="form" onSubmit={handleResetPasswordSubmit} noValidate>
          <DialogContent>
            <DialogContentText sx={{ mb: 2 }}>
              Set a new temporary password for <strong>{resetTarget?.email}</strong>. The account
              will be flagged to require a password change upon next login.
            </DialogContentText>
            {resetError && (
              <Alert severity="error" sx={{ mb: 2 }}>
                {resetError}
              </Alert>
            )}
            <TextField
              label="New Temporary Password"
              type="password"
              value={resetPasswordValue}
              onChange={(e) => setResetPasswordValue(e.target.value)}
              required
              fullWidth
              helperText="Min 8 chars with uppercase, lowercase, and digit"
            />
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setResetTarget(null)}>Cancel</Button>
            <Button type="submit" variant="contained" color="warning" disabled={resetSubmitting}>
              {resetSubmitting ? 'Resetting...' : 'Reset Password'}
            </Button>
          </DialogActions>
        </Box>
      </Dialog>
      {/* Admin Complete Document Tracking & History Modal */}
      <Dialog
        open={historyModalOpen}
        onClose={() => setHistoryModalOpen(false)}
        maxWidth="md"
        fullWidth
      >
        <DialogTitle>
          Complete Document Tracking &amp; Audit History
          {historyDoc ? ` — ${historyDoc.title}` : ''}
        </DialogTitle>
        <DialogContent dividers>
          {historyLoading ? (
            <Box sx={{ display: 'flex', justifyContent: 'center', py: 4 }}>
              <CircularProgress />
            </Box>
          ) : historyDoc ? (
            <DocumentTrackingTimeline document={historyDoc} />
          ) : null}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setHistoryModalOpen(false)}>Close</Button>
        </DialogActions>
      </Dialog>
    </Container>
  );
}
