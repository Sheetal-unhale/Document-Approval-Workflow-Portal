import React, { useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Checkbox,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
  FormControl,
  FormControlLabel,
  FormGroup,
  FormLabel,
  InputLabel,
  MenuItem,
  Paper,
  Select,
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
import StatusBadge from './StatusBadge';

const CODE_REGEX = /^[A-Z][A-Z0-9_]{1,63}$/;
const DEFAULT_ALLOWED_EXTENSIONS = ['pdf', 'docx'];

function toggleExtensionSelection(currentList, ext) {
  const normalized = currentList && currentList.length > 0 ? [...currentList] : [];
  if (normalized.includes(ext)) {
    return normalized.filter((item) => item !== ext);
  }
  return DEFAULT_ALLOWED_EXTENSIONS.filter((item) => item === ext || normalized.includes(item));
}

function isDefaultExtensions(exts) {
  return (
    Array.isArray(exts) &&
    exts.length === 2 &&
    exts.includes('pdf') &&
    exts.includes('docx')
  );
}

export default function AdminDocumentTypesWorkflowSection({
  documentTypes = [],
  approvers = [],
  onRefresh,
  onSuccess,
  onError,
}) {
  const activeApprovers = approvers.filter(
    (a) => a.active && (a.roles || []).includes('APPROVER')
  );

  // Create Document Type Dialog
  const [createOpen, setCreateOpen] = useState(false);
  const [createForm, setCreateForm] = useState({
    code: '',
    name: '',
    description: '',
    allowedExtensions: [...DEFAULT_ALLOWED_EXTENSIONS],
  });
  const [createError, setCreateError] = useState('');
  const [createSubmitting, setCreateSubmitting] = useState(false);

  // Edit Document Type Dialog
  const [editTarget, setEditTarget] = useState(null);
  const [editForm, setEditForm] = useState({
    name: '',
    description: '',
    active: true,
    allowedExtensions: [...DEFAULT_ALLOWED_EXTENSIONS],
  });
  const [editError, setEditError] = useState('');
  const [editSubmitting, setEditSubmitting] = useState(false);

  // Toggle Active Confirmation Dialog
  const [toggleTarget, setToggleTarget] = useState(null);
  const [toggleSubmitting, setToggleSubmitting] = useState(false);

  // Configure Workflow Dialog
  const [wfTarget, setWfTarget] = useState(null);
  const [wfForm, setWfForm] = useState({ approver1Id: '', approver2Id: '' });
  const [wfError, setWfError] = useState('');
  const [wfLoading, setWfLoading] = useState(false);
  const [wfSubmitting, setWfSubmitting] = useState(false);

  // Create Document Type
  const handleOpenCreate = () => {
    setCreateForm({
      code: '',
      name: '',
      description: '',
      allowedExtensions: [...DEFAULT_ALLOWED_EXTENSIONS],
    });
    setCreateError('');
    setCreateOpen(true);
  };

  const handleCreateSubmit = async (e) => {
    e.preventDefault();
    setCreateError('');

    const normalizedCode = createForm.code.trim().toUpperCase();
    if (!normalizedCode || !createForm.name.trim()) {
      setCreateError('Document type code and display name are required');
      return;
    }
    if (!CODE_REGEX.test(normalizedCode)) {
      setCreateError(
        'Code must start with an uppercase letter and contain only uppercase letters, digits, or underscores'
      );
      return;
    }
    if (!createForm.allowedExtensions || createForm.allowedExtensions.length === 0) {
      setCreateError('Select at least one allowed file extension (.pdf or .docx)');
      return;
    }

    setCreateSubmitting(true);
    try {
      const payload = {
        code: normalizedCode,
        name: createForm.name.trim(),
        description: createForm.description.trim() || null,
        active: true,
      };
      if (!isDefaultExtensions(createForm.allowedExtensions)) {
        payload.allowedExtensions = createForm.allowedExtensions;
      }
      await axiosClient.post('/admin/document-types', payload);
      setCreateOpen(false);
      onSuccess?.(`Document type ${normalizedCode} created`);
      await onRefresh?.();
    } catch (err) {
      setCreateError(extractApiError(err, 'Failed to create document type').message);
    } finally {
      setCreateSubmitting(false);
    }
  };

  // Edit Document Type
  const handleOpenEdit = (dt) => {
    setEditTarget(dt);
    setEditForm({
      name: dt.name || '',
      description: dt.description || '',
      active: Boolean(dt.active),
      allowedExtensions:
        dt.allowedExtensions && dt.allowedExtensions.length > 0
          ? [...dt.allowedExtensions]
          : [...DEFAULT_ALLOWED_EXTENSIONS],
    });
    setEditError('');
  };

  const handleEditSubmit = async (e) => {
    e.preventDefault();
    if (!editTarget) return;
    setEditError('');

    if (!editForm.name.trim()) {
      setEditError('Display name is required');
      return;
    }
    if (!editForm.allowedExtensions || editForm.allowedExtensions.length === 0) {
      setEditError('Select at least one allowed file extension (.pdf or .docx)');
      return;
    }

    setEditSubmitting(true);
    try {
      await axiosClient.put(`/admin/document-types/${editTarget.id}`, {
        name: editForm.name.trim(),
        description: editForm.description.trim() || null,
        active: editForm.active,
        allowedExtensions: editForm.allowedExtensions,
      });
      setEditTarget(null);
      onSuccess?.(`Document type ${editTarget.code} updated`);
      await onRefresh?.();
    } catch (err) {
      setEditError(extractApiError(err, 'Failed to update document type').message);
    } finally {
      setEditSubmitting(false);
    }
  };

  // Toggle Document Type Active Status
  const handleConfirmToggleType = async () => {
    if (!toggleTarget) return;
    setToggleSubmitting(true);
    try {
      const nextActive = !toggleTarget.active;
      await axiosClient.put(`/admin/document-types/${toggleTarget.id}`, {
        name: toggleTarget.name,
        description: toggleTarget.description || null,
        active: nextActive,
      });
      setToggleTarget(null);
      onSuccess?.(
        `Document type ${toggleTarget.code} ${nextActive ? 'activated' : 'deactivated'}`
      );
      await onRefresh?.();
    } catch (err) {
      onError?.(extractApiError(err, 'Failed to toggle document type status').message);
      setToggleTarget(null);
    } finally {
      setToggleSubmitting(false);
    }
  };

  // Open Workflow Config Modal & Fetch Latest Assignment from Backend
  const handleOpenWorkflow = async (dt) => {
    setWfTarget(dt);
    setWfError('');
    setWfLoading(true);

    const fallbackSteps = dt.steps || [];
    const s1 = fallbackSteps.find((s) => s.stepOrder === 1);
    const s2 = fallbackSteps.find((s) => s.stepOrder === 2);
    setWfForm({
      approver1Id: s1?.approverId ? String(s1.approverId) : '',
      approver2Id: s2?.approverId ? String(s2.approverId) : '',
    });

    try {
      const res = await axiosClient.get(`/admin/document-types/${dt.id}/workflow`);
      const fetchedSteps = res.data?.steps || [];
      const fetchedStep1 = fetchedSteps.find((s) => s.stepOrder === 1);
      const fetchedStep2 = fetchedSteps.find((s) => s.stepOrder === 2);

      const isStep1Active = activeApprovers.some((a) => a.id === fetchedStep1?.approverId);
      const isStep2Active = activeApprovers.some((a) => a.id === fetchedStep2?.approverId);

      setWfForm({
        approver1Id: isStep1Active ? String(fetchedStep1.approverId) : '',
        approver2Id: isStep2Active ? String(fetchedStep2.approverId) : '',
      });
    } catch (err) {
      setWfError(extractApiError(err, 'Failed to load workflow configuration').message);
    } finally {
      setWfLoading(false);
    }
  };

  const handleWorkflowSubmit = async (e) => {
    e.preventDefault();
    if (!wfTarget) return;
    setWfError('');

    if (!wfForm.approver1Id || !wfForm.approver2Id) {
      setWfError('Both Level 1 and Level 2 approvers must be selected');
      return;
    }

    if (wfForm.approver1Id === wfForm.approver2Id) {
      setWfError('Level 1 and Level 2 approvers must be different users');
      return;
    }

    setWfSubmitting(true);
    try {
      await axiosClient.put(`/admin/document-types/${wfTarget.id}/workflow`, {
        approver1Id: Number(wfForm.approver1Id),
        approver2Id: Number(wfForm.approver2Id),
      });
      setWfTarget(null);
      onSuccess?.(`Saved two-step approval workflow for ${wfTarget.name} (${wfTarget.code})`);
      await onRefresh?.();
    } catch (err) {
      setWfError(extractApiError(err, 'Failed to save workflow configuration').message);
    } finally {
      setWfSubmitting(false);
    }
  };

  const renderStepSummary = (dt, order) => {
    const step = (dt.steps || []).find((s) => s.stepOrder === order);
    if (!step) {
      return (
        <Typography variant="caption" color="error">
          Not assigned
        </Typography>
      );
    }
    return (
      <Box>
        <Typography variant="body2" fontWeight={500}>
          {step.approverFullName}
        </Typography>
        <Typography variant="caption" color="text.secondary">
          {step.approverEmail}
        </Typography>
      </Box>
    );
  };

  return (
    <Paper id="workflows" sx={{ p: 3, mb: 4 }} elevation={1}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        justifyContent="space-between"
        alignItems={{ xs: 'flex-start', sm: 'center' }}
        spacing={1.5}
        sx={{ mb: 2 }}
      >
        <Box>
          <Typography variant="h6" fontWeight={600}>
            Document Types &amp; Sequential Approval Workflows ({documentTypes.length})
          </Typography>
          <Typography variant="body2" color="text.secondary">
            Configure document types and assign distinct active Level 1 and Level 2 approvers.
          </Typography>
        </Box>
        <Button variant="contained" size="small" onClick={handleOpenCreate}>
          Add Document Type
        </Button>
      </Stack>

      {documentTypes.length === 0 ? (
        <Alert severity="info">No document types configured yet.</Alert>
      ) : (
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>Code</TableCell>
                <TableCell>Display Name</TableCell>
                <TableCell>Allowed Files</TableCell>
                <TableCell>Type Status</TableCell>
                <TableCell>Level 1 Approver</TableCell>
                <TableCell>Level 2 Approver</TableCell>
                <TableCell>Workflow Readiness</TableCell>
                <TableCell align="right">Actions</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {documentTypes.map((dt) => (
                <TableRow key={dt.id}>
                  <TableCell>
                    <Chip label={dt.code} size="small" variant="outlined" />
                  </TableCell>
                  <TableCell sx={{ fontWeight: 600 }}>{dt.name}</TableCell>
                  <TableCell>
                    <Stack direction="row" spacing={0.5}>
                      {(dt.allowedExtensions && dt.allowedExtensions.length > 0
                        ? dt.allowedExtensions
                        : DEFAULT_ALLOWED_EXTENSIONS
                      ).map((ext) => (
                        <Chip key={ext} label={`.${ext}`} size="small" variant="outlined" />
                      ))}
                    </Stack>
                  </TableCell>
                  <TableCell>
                    <StatusBadge
                      status={dt.active ? 'ACTIVE' : 'INACTIVE'}
                      label={dt.active ? 'Active' : 'Inactive'}
                    />
                  </TableCell>
                  <TableCell>{renderStepSummary(dt, 1)}</TableCell>
                  <TableCell>{renderStepSummary(dt, 2)}</TableCell>
                  <TableCell>
                    <Chip
                      label={dt.workflowComplete ? 'Configured (2 Levels)' : 'Incomplete'}
                      color={dt.workflowComplete ? 'success' : 'warning'}
                      size="small"
                      variant="outlined"
                    />
                  </TableCell>
                  <TableCell align="right">
                    <Stack direction="row" spacing={1} justifyContent="flex-end">
                      <Button
                        size="small"
                        variant="contained"
                        onClick={() => handleOpenWorkflow(dt)}
                      >
                        Configure Workflow
                      </Button>
                      <Button
                        size="small"
                        variant="outlined"
                        onClick={() => handleOpenEdit(dt)}
                      >
                        Edit Type
                      </Button>
                      <Button
                        size="small"
                        variant="outlined"
                        color={dt.active ? 'error' : 'success'}
                        onClick={() => setToggleTarget(dt)}
                      >
                        {dt.active ? 'Deactivate Type' : 'Activate Type'}
                      </Button>
                    </Stack>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      {/* Create Document Type Dialog */}
      <Dialog open={createOpen} onClose={() => setCreateOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>Create Document Type</DialogTitle>
        <Box component="form" onSubmit={handleCreateSubmit} noValidate>
          <DialogContent>
            {createError && (
              <Alert severity="error" sx={{ mb: 2 }}>
                {createError}
              </Alert>
            )}
            <Stack spacing={2} sx={{ mt: 1 }}>
              <TextField
                label="Document Type Code"
                value={createForm.code}
                onChange={(e) =>
                  setCreateForm({ ...createForm, code: e.target.value.toUpperCase() })
                }
                placeholder="EXPENSE_REPORT"
                helperText="Uppercase letters, digits, and underscores"
                required
                fullWidth
              />
              <TextField
                label="Display Name"
                value={createForm.name}
                onChange={(e) => setCreateForm({ ...createForm, name: e.target.value })}
                placeholder="Expense Report"
                required
                fullWidth
              />
              <TextField
                label="Description"
                value={createForm.description}
                onChange={(e) => setCreateForm({ ...createForm, description: e.target.value })}
                multiline
                rows={2}
                fullWidth
              />
              <FormControl component="fieldset">
                <FormLabel component="legend" sx={{ fontSize: '0.85rem' }}>
                  Allowed File Extensions
                </FormLabel>
                <FormGroup row>
                  {DEFAULT_ALLOWED_EXTENSIONS.map((ext) => (
                    <FormControlLabel
                      key={ext}
                      control={
                        <Checkbox
                          size="small"
                          checked={createForm.allowedExtensions.includes(ext)}
                          onChange={() =>
                            setCreateForm({
                              ...createForm,
                              allowedExtensions: toggleExtensionSelection(
                                createForm.allowedExtensions,
                                ext
                              ),
                            })
                          }
                        />
                      }
                      label={`.${ext.toUpperCase()}`}
                    />
                  ))}
                </FormGroup>
              </FormControl>
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setCreateOpen(false)}>Cancel</Button>
            <Button type="submit" variant="contained" disabled={createSubmitting}>
              {createSubmitting ? 'Creating...' : 'Save Document Type'}
            </Button>
          </DialogActions>
        </Box>
      </Dialog>

      {/* Edit Document Type Dialog */}
      <Dialog open={Boolean(editTarget)} onClose={() => setEditTarget(null)} maxWidth="xs" fullWidth>
        <DialogTitle>Edit Document Type ({editTarget?.code})</DialogTitle>
        <Box component="form" onSubmit={handleEditSubmit} noValidate>
          <DialogContent>
            {editError && (
              <Alert severity="error" sx={{ mb: 2 }}>
                {editError}
              </Alert>
            )}
            <Stack spacing={2} sx={{ mt: 1 }}>
              <TextField
                label="Display Name"
                value={editForm.name}
                onChange={(e) => setEditForm({ ...editForm, name: e.target.value })}
                required
                fullWidth
              />
              <TextField
                label="Description"
                value={editForm.description}
                onChange={(e) => setEditForm({ ...editForm, description: e.target.value })}
                multiline
                rows={2}
                fullWidth
              />
              <FormControl component="fieldset">
                <FormLabel component="legend" sx={{ fontSize: '0.85rem' }}>
                  Allowed File Extensions
                </FormLabel>
                <FormGroup row>
                  {DEFAULT_ALLOWED_EXTENSIONS.map((ext) => (
                    <FormControlLabel
                      key={ext}
                      control={
                        <Checkbox
                          size="small"
                          checked={editForm.allowedExtensions.includes(ext)}
                          onChange={() =>
                            setEditForm({
                              ...editForm,
                              allowedExtensions: toggleExtensionSelection(
                                editForm.allowedExtensions,
                                ext
                              ),
                            })
                          }
                        />
                      }
                      label={`.${ext.toUpperCase()}`}
                    />
                  ))}
                </FormGroup>
              </FormControl>
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setEditTarget(null)}>Cancel</Button>
            <Button type="submit" variant="contained" disabled={editSubmitting}>
              {editSubmitting ? 'Saving...' : 'Update Document Type'}
            </Button>
          </DialogActions>
        </Box>
      </Dialog>

      {/* Activate / Deactivate Document Type Confirmation */}
      <Dialog
        open={Boolean(toggleTarget)}
        onClose={() => setToggleTarget(null)}
        maxWidth="xs"
        fullWidth
      >
        <DialogTitle>
          {toggleTarget?.active ? 'Deactivate Document Type?' : 'Activate Document Type?'}
        </DialogTitle>
        <DialogContent>
          <DialogContentText>
            Are you sure you want to {toggleTarget?.active ? 'deactivate' : 'activate'}{' '}
            <strong>{toggleTarget?.name}</strong> ({toggleTarget?.code})?
            {toggleTarget?.active && ' New submissions of this type will be blocked while inactive.'}
          </DialogContentText>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setToggleTarget(null)}>Cancel</Button>
          <Button
            variant="contained"
            color={toggleTarget?.active ? 'error' : 'success'}
            onClick={handleConfirmToggleType}
            disabled={toggleSubmitting}
          >
            Confirm Type Status
          </Button>
        </DialogActions>
      </Dialog>

      {/* Configure Sequential Workflow Dialog */}
      <Dialog open={Boolean(wfTarget)} onClose={() => setWfTarget(null)} maxWidth="sm" fullWidth>
        <DialogTitle>
          Configure Workflow: {wfTarget?.name} ({wfTarget?.code})
        </DialogTitle>
        <Box component="form" onSubmit={handleWorkflowSubmit} noValidate>
          <DialogContent>
            <DialogContentText sx={{ mb: 2 }}>
              Select two distinct active APPROVER accounts. Level 1 reviews first; once Level 1
              approves, Level 2 is activated.
            </DialogContentText>
            {activeApprovers.length < 2 && (
              <Alert severity="warning" sx={{ mb: 2 }}>
                At least two active APPROVER accounts are required to complete workflow
                configuration.
              </Alert>
            )}
            {wfError && (
              <Alert severity="error" sx={{ mb: 2 }}>
                {wfError}
              </Alert>
            )}
            <Stack spacing={2.5} sx={{ mt: 1 }}>
              <FormControl fullWidth required disabled={wfLoading}>
                <InputLabel id="level1-approver-label">Level 1 Approver</InputLabel>
                <Select
                  labelId="level1-approver-label"
                  id="level1-approver-select"
                  label="Level 1 Approver"
                  value={wfForm.approver1Id}
                  onChange={(e) => setWfForm({ ...wfForm, approver1Id: e.target.value })}
                >
                  {activeApprovers.map((app) => (
                    <MenuItem key={app.id} value={String(app.id)}>
                      {app.fullName} ({app.email})
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>

              <FormControl fullWidth required disabled={wfLoading}>
                <InputLabel id="level2-approver-label">Level 2 Approver</InputLabel>
                <Select
                  labelId="level2-approver-label"
                  id="level2-approver-select"
                  label="Level 2 Approver"
                  value={wfForm.approver2Id}
                  onChange={(e) => setWfForm({ ...wfForm, approver2Id: e.target.value })}
                >
                  {activeApprovers.map((app) => (
                    <MenuItem key={app.id} value={String(app.id)}>
                      {app.fullName} ({app.email})
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setWfTarget(null)}>Cancel</Button>
            <Button
              type="submit"
              variant="contained"
              disabled={wfSubmitting || wfLoading || activeApprovers.length < 2}
            >
              {wfSubmitting ? 'Saving...' : 'Save Workflow'}
            </Button>
          </DialogActions>
        </Box>
      </Dialog>
    </Paper>
  );
}
