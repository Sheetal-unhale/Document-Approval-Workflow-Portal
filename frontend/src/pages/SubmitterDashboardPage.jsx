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
  DialogTitle,
  Divider,
  FormControl,
  Grid,
  InputLabel,
  LinearProgress,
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
import DocumentTrackingTimeline from '../components/DocumentTrackingTimeline';
import StatusBadge from '../components/StatusBadge';

const DEFAULT_MAX_UPLOAD_BYTES =
  Number(import.meta.env.VITE_MAX_UPLOAD_SIZE_BYTES) || 10 * 1024 * 1024;
const ALLOWED_EXTENSIONS = ['pdf', 'docx'];

function getFileExtension(filename) {
  if (!filename || !filename.includes('.')) return '';
  return filename.split('.').pop().trim().toLowerCase();
}

function buildAcceptAttribute(allowedExts) {
  const exts = allowedExts && allowedExts.length > 0 ? allowedExts : ALLOWED_EXTENSIONS;
  const parts = [];
  if (exts.includes('pdf')) {
    parts.push('.pdf', 'application/pdf');
  }
  if (exts.includes('docx')) {
    parts.push(
      '.docx',
      'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
    );
  }
  return parts.join(',');
}

function formatExtensionLabels(allowedExts) {
  const exts = allowedExts && allowedExts.length > 0 ? allowedExts : ALLOWED_EXTENSIONS;
  return exts.map((ext) => ext.toUpperCase()).join(', ');
}

function buildInvalidExtensionMessage(allowedExts) {
  const exts = allowedExts && allowedExts.length > 0 ? allowedExts : ALLOWED_EXTENSIONS;
  if (exts.length === 2 && exts.includes('pdf') && exts.includes('docx')) {
    return 'Invalid file format. Only PDF (.pdf) and Word (.docx) files are allowed.';
  }
  const formatted = exts.map((ext) => `.${ext.toUpperCase()}`).join(', ');
  return `Invalid file format for the selected document type. Allowed: ${formatted}.`;
}

function extractLatestRejectionComment(doc) {
  if (!doc) return '';
  const rejectedReq = (doc.approvalRequests || []).find((r) => r.status === 'REJECTED');
  if (rejectedReq?.comments) return rejectedReq.comments;
  const rejectedHist = [...(doc.history || [])]
    .reverse()
    .find((h) => h.action === 'REJECTED' && h.comments);
  return rejectedHist?.comments || '';
}

function formatBytes(bytes) {
  if (!bytes && bytes !== 0) return '';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

function SummaryCard({ label, value, color = 'primary.main', testId }) {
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

export default function SubmitterDashboardPage() {
  const [dashboard, setDashboard] = useState(null);
  const [documents, setDocuments] = useState([]);
  const [activeDocTypes, setActiveDocTypes] = useState([]);
  const [loading, setLoading] = useState(true);
  const [pageError, setPageError] = useState('');
  const [successMessage, setSuccessMessage] = useState('');

  // Submit Document Modal State
  const [submitOpen, setSubmitOpen] = useState(false);
  const [submitForm, setSubmitForm] = useState({
    title: '',
    documentTypeCode: '',
    description: '',
  });
  const [selectedFile, setSelectedFile] = useState(null);
  const [submitError, setSubmitError] = useState('');
  const [uploading, setUploading] = useState(false);
  const [uploadProgress, setUploadProgress] = useState(0);

  // Document Details Modal State
  const [detailOpen, setDetailOpen] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [selectedDocument, setSelectedDocument] = useState(null);
  const [detailError, setDetailError] = useState('');

  // Edit & Resubmit Rejected Document Modal State
  const [editTarget, setEditTarget] = useState(null);
  const [editForm, setEditForm] = useState({
    title: '',
    documentTypeCode: '',
    description: '',
  });
  const [editFile, setEditFile] = useState(null);
  const [editError, setEditError] = useState('');
  const [resubmitting, setResubmitting] = useState(false);
  const [resubmitProgress, setResubmitProgress] = useState(0);

  const getAllowedExtensionsForCode = useCallback(
    (code) => {
      const matched = activeDocTypes.find((dt) => dt.code === code);
      if (matched?.allowedExtensions && matched.allowedExtensions.length > 0) {
        return matched.allowedExtensions;
      }
      return ALLOWED_EXTENSIONS;
    },
    [activeDocTypes]
  );

  const submitAllowedExts = getAllowedExtensionsForCode(submitForm.documentTypeCode);
  const editAllowedExts = getAllowedExtensionsForCode(editForm.documentTypeCode);

  const loadSubmitterData = useCallback(async () => {
    setLoading(true);
    setPageError('');
    try {
      const [dashRes, docsRes, typesRes] = await Promise.all([
        axiosClient.get('/documents/my/dashboard'),
        axiosClient.get('/documents/my?page=0&size=50'),
        axiosClient.get('/document-types/active'),
      ]);
      setDashboard(dashRes.data);
      setDocuments(docsRes.data?.content || []);
      setActiveDocTypes(typesRes.data || []);
    } catch (err) {
      setPageError(extractApiError(err, 'Failed to load Submitter dashboard').message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadSubmitterData();
  }, [loadSubmitterData]);

  const handleOpenSubmitModal = () => {
    setSubmitForm({
      title: '',
      documentTypeCode: activeDocTypes[0]?.code || '',
      description: '',
    });
    setSelectedFile(null);
    setSubmitError('');
    setUploadProgress(0);
    setSubmitOpen(true);
  };

  const validateAndSelectFile = (file, allowedExts, setErrorFn, setFileFn) => {
    setErrorFn('');
    if (!file) {
      setFileFn(null);
      return;
    }

    const ext = getFileExtension(file.name);
    if (!allowedExts.includes(ext)) {
      setErrorFn(buildInvalidExtensionMessage(allowedExts));
      setFileFn(null);
      return;
    }

    if (file.size > DEFAULT_MAX_UPLOAD_BYTES) {
      setErrorFn(
        `Selected file exceeds the maximum allowed upload size (${formatBytes(
          DEFAULT_MAX_UPLOAD_BYTES
        )}).`
      );
      setFileFn(null);
      return;
    }

    setFileFn(file);
  };

  const handleFileChange = (e) => {
    const file = e.target.files?.[0] || null;
    validateAndSelectFile(file, submitAllowedExts, setSubmitError, setSelectedFile);
  };

  const handleSubmitTypeChange = (nextCode) => {
    const nextAllowed = getAllowedExtensionsForCode(nextCode);
    setSubmitForm({ ...submitForm, documentTypeCode: nextCode });
    if (selectedFile) {
      const ext = getFileExtension(selectedFile.name);
      if (!nextAllowed.includes(ext)) {
        setSelectedFile(null);
        setSubmitError(buildInvalidExtensionMessage(nextAllowed));
      } else {
        setSubmitError('');
      }
    }
  };

  const handleSubmitDocument = async (e) => {
    e.preventDefault();
    setSubmitError('');
    setSuccessMessage('');

    if (!submitForm.title.trim() || submitForm.title.trim().length < 2) {
      setSubmitError('Document title must be at least 2 characters');
      return;
    }
    if (!submitForm.documentTypeCode) {
      setSubmitError('Please select a document type');
      return;
    }
    if (!selectedFile) {
      setSubmitError('Please attach a PDF or DOCX document file');
      return;
    }

    const formData = new FormData();
    formData.append('title', submitForm.title.trim());
    formData.append('documentTypeCode', submitForm.documentTypeCode);
    if (submitForm.description.trim()) {
      formData.append('description', submitForm.description.trim());
    }
    formData.append('file', selectedFile);

    setUploading(true);
    setUploadProgress(0);

    try {
      await axiosClient.post('/documents', formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
        onUploadProgress: (progressEvent) => {
          if (progressEvent.total) {
            const pct = Math.round((progressEvent.loaded * 100) / progressEvent.total);
            setUploadProgress(pct);
          }
        },
      });
      setSubmitOpen(false);
      setSuccessMessage(`Document "${submitForm.title.trim()}" submitted for two-step approval.`);
      await loadSubmitterData();
    } catch (err) {
      setSubmitError(extractApiError(err, 'Failed to submit document').message);
    } finally {
      setUploading(false);
    }
  };

  const handleOpenEditResubmit = (doc) => {
    setDetailOpen(false);
    setEditTarget(doc);
    setEditForm({
      title: doc.title || '',
      documentTypeCode: doc.documentTypeCode || activeDocTypes[0]?.code || '',
      description: doc.description || '',
    });
    setEditFile(null);
    setEditError('');
    setResubmitProgress(0);
  };

  const handleEditFileChange = (e) => {
    const file = e.target.files?.[0] || null;
    validateAndSelectFile(file, editAllowedExts, setEditError, setEditFile);
  };

  const handleEditTypeChange = (nextCode) => {
    const nextAllowed = getAllowedExtensionsForCode(nextCode);
    setEditForm({ ...editForm, documentTypeCode: nextCode });
    if (editFile) {
      const ext = getFileExtension(editFile.name);
      if (!nextAllowed.includes(ext)) {
        setEditFile(null);
        setEditError(buildInvalidExtensionMessage(nextAllowed));
      } else {
        setEditError('');
      }
    } else if (editTarget?.originalFilename) {
      const existingExt = getFileExtension(editTarget.originalFilename);
      if (!nextAllowed.includes(existingExt)) {
        setEditError(
          `Existing attachment (${editTarget.originalFilename}) is not allowed for ${nextCode}. Please upload a compatible file (${formatExtensionLabels(nextAllowed)}).`
        );
      } else {
        setEditError('');
      }
    }
  };

  const handleResubmitDocument = async (e) => {
    e.preventDefault();
    if (!editTarget) return;
    setEditError('');
    setSuccessMessage('');

    if (!editForm.title.trim() || editForm.title.trim().length < 2) {
      setEditError('Document title must be at least 2 characters');
      return;
    }
    if (!editForm.documentTypeCode) {
      setEditError('Please select a document type');
      return;
    }
    if (!editFile && editTarget.originalFilename) {
      const existingExt = getFileExtension(editTarget.originalFilename);
      if (!editAllowedExts.includes(existingExt)) {
        setEditError(
          `Existing attachment (${editTarget.originalFilename}) is not allowed for ${editForm.documentTypeCode}. Please upload a compatible file (${formatExtensionLabels(editAllowedExts)}).`
        );
        return;
      }
    }

    const formData = new FormData();
    formData.append('title', editForm.title.trim());
    formData.append('documentTypeCode', editForm.documentTypeCode);
    if (editForm.description.trim()) {
      formData.append('description', editForm.description.trim());
    }
    if (editFile) {
      formData.append('file', editFile);
    }

    setResubmitting(true);
    setResubmitProgress(0);
    try {
      await axiosClient.put(`/documents/${editTarget.id}/resubmit`, formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
        onUploadProgress: (progressEvent) => {
          if (progressEvent.total) {
            const pct = Math.round((progressEvent.loaded * 100) / progressEvent.total);
            setResubmitProgress(pct);
          }
        },
      });
      const updatedTitle = editForm.title.trim();
      setEditTarget(null);
      setSuccessMessage(
        `Document "${updatedTitle}" edited and resubmitted for Level 1 approval.`
      );
      await loadSubmitterData();
    } catch (err) {
      setEditError(extractApiError(err, 'Failed to resubmit document').message);
    } finally {
      setResubmitting(false);
    }
  };

  const handleOpenDetails = async (docId) => {
    setDetailOpen(true);
    setDetailLoading(true);
    setDetailError('');
    setSelectedDocument(null);
    try {
      const res = await axiosClient.get(`/documents/${docId}`);
      setSelectedDocument(res.data);
    } catch (err) {
      setDetailError(extractApiError(err, 'Unable to load document details').message);
    } finally {
      setDetailLoading(false);
    }
  };

  const handleDownloadAttachment = async (docId, originalFilename) => {
    setPageError('');
    try {
      const res = await axiosClient.get(`/documents/${docId}/download`, {
        responseType: 'blob',
      });
      const blobUrl = window.URL.createObjectURL(new Blob([res.data]));
      const link = document.createElement('a');
      link.href = blobUrl;
      link.setAttribute('download', originalFilename || `document-${docId}`);
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.URL.revokeObjectURL(blobUrl);
    } catch (err) {
      setPageError(extractApiError(err, 'Failed to download attachment').message);
    }
  };

  const renderCurrentStepLabel = (doc) => {
    const reqs = doc.approvalRequests || [];
    const activeReq = reqs.find((r) => r.status === 'PENDING');
    if (doc.status === 'APPROVED') return 'Completed (Both Levels Approved)';
    if (doc.status === 'REJECTED') return 'Stopped (Rejected)';
    if (activeReq) {
      return `Level ${activeReq.stepOrder}: ${activeReq.approverFullName}`;
    }
    return doc.status;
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
            Submitter Workspace
          </Typography>
          <Typography variant="body2" color="text.secondary">
            Upload Invoice and Purchase Request documents and track sequential Level 1 and Level 2
            approvals.
          </Typography>
        </Box>
        <Stack direction="row" spacing={1.5}>
          <Button variant="outlined" onClick={loadSubmitterData} disabled={loading}>
            Refresh
          </Button>
          <Button variant="contained" onClick={handleOpenSubmitModal}>
            Submit Document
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
        <Box
          sx={{ display: 'flex', justifyContent: 'center', py: 8 }}
          data-testid="submitter-loading"
        >
          <CircularProgress />
        </Box>
      ) : (
        <>
          {/* Submitter KPI Summary Cards */}
          <Grid container spacing={2.5} sx={{ mb: 4 }}>
            <Grid item xs={12} sm={6} md={3}>
              <SummaryCard
                label="Total Submissions"
                value={dashboard?.totalSubmissions ?? 0}
                testId="submitter-total-submissions"
              />
            </Grid>
            <Grid item xs={12} sm={6} md={3}>
              <SummaryCard
                label="Pending"
                value={dashboard?.pendingDocuments ?? 0}
                color="warning.main"
                testId="submitter-pending-documents"
              />
            </Grid>
            <Grid item xs={12} sm={6} md={3}>
              <SummaryCard
                label="Approved"
                value={dashboard?.approvedDocuments ?? 0}
                color="success.main"
                testId="submitter-approved-documents"
              />
            </Grid>
            <Grid item xs={12} sm={6} md={3}>
              <SummaryCard
                label="Rejected"
                value={dashboard?.rejectedDocuments ?? 0}
                color="error.main"
                testId="submitter-rejected-documents"
              />
            </Grid>
          </Grid>

          {/* My Submitted Documents Table */}
          <Paper id="documents" sx={{ p: 3 }} elevation={1}>
            <Typography variant="h6" fontWeight={600} sx={{ mb: 2 }}>
              My Submitted Documents ({documents.length})
            </Typography>

            {documents.length === 0 ? (
              <Alert severity="info">
                You have not submitted any documents yet. Click &ldquo;Submit Document&rdquo; to
                upload a PDF or DOCX for approval.
              </Alert>
            ) : (
              <TableContainer>
                <Table size="small">
                  <TableHead>
                    <TableRow>
                      <TableCell>ID</TableCell>
                      <TableCell>Title</TableCell>
                      <TableCell>Type</TableCell>
                      <TableCell>Attachment</TableCell>
                      <TableCell>Status</TableCell>
                      <TableCell>Current Stage</TableCell>
                      <TableCell align="right">Actions</TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {documents.map((doc) => (
                      <TableRow key={doc.id}>
                        <TableCell>#{doc.id}</TableCell>
                        <TableCell sx={{ fontWeight: 600 }}>{doc.title}</TableCell>
                        <TableCell>
                          <Chip
                            label={doc.documentTypeName || doc.documentTypeCode}
                            size="small"
                            variant="outlined"
                          />
                        </TableCell>
                        <TableCell>
                          <Typography variant="body2">{doc.originalFilename}</Typography>
                          <Typography variant="caption" color="text.secondary">
                            {formatBytes(doc.fileSize)}
                          </Typography>
                        </TableCell>
                        <TableCell>
                          <StatusBadge status={doc.status} />
                        </TableCell>
                        <TableCell>
                          <Typography variant="body2">{renderCurrentStepLabel(doc)}</Typography>
                        </TableCell>
                        <TableCell align="right">
                          <Stack direction="row" spacing={1} justifyContent="flex-end">
                            {doc.status === 'REJECTED' && (
                              <Button
                                size="small"
                                variant="contained"
                                color="warning"
                                onClick={() => handleOpenEditResubmit(doc)}
                              >
                                Edit &amp; Resubmit
                              </Button>
                            )}
                            <Button
                              size="small"
                              variant="outlined"
                              onClick={() => handleOpenDetails(doc.id)}
                            >
                              View Details
                            </Button>
                            <Button
                              size="small"
                              variant="outlined"
                              onClick={() =>
                                handleDownloadAttachment(doc.id, doc.originalFilename)
                              }
                            >
                              Download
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
        </>
      )}

      {/* Submit Document Modal */}
      <Dialog
        open={submitOpen}
        onClose={() => !uploading && setSubmitOpen(false)}
        maxWidth="sm"
        fullWidth
      >
        <DialogTitle>Submit Document for Approval</DialogTitle>
        <Box component="form" onSubmit={handleSubmitDocument} noValidate>
          <DialogContent>
            {submitError && (
              <Alert severity="error" sx={{ mb: 2 }}>
                {submitError}
              </Alert>
            )}

            {activeDocTypes.length === 0 && (
              <Alert severity="warning" sx={{ mb: 2 }}>
                No active document types are currently available for submission.
              </Alert>
            )}

            <Stack spacing={2.5} sx={{ mt: 1 }}>
              <TextField
                label="Document Title"
                value={submitForm.title}
                onChange={(e) => setSubmitForm({ ...submitForm, title: e.target.value })}
                required
                fullWidth
                disabled={uploading}
              />

              <FormControl fullWidth required disabled={uploading || activeDocTypes.length === 0}>
                <InputLabel id="submit-doc-type-label">Document Type</InputLabel>
                <Select
                  labelId="submit-doc-type-label"
                  id="submit-doc-type-select"
                  label="Document Type"
                  value={submitForm.documentTypeCode}
                  onChange={(e) => handleSubmitTypeChange(e.target.value)}
                >
                  {activeDocTypes.map((dt) => (
                    <MenuItem key={dt.code} value={dt.code}>
                      {dt.name} ({dt.code})
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>

              <TextField
                label="Description"
                value={submitForm.description}
                onChange={(e) => setSubmitForm({ ...submitForm, description: e.target.value })}
                multiline
                rows={3}
                fullWidth
                disabled={uploading}
              />

              <Box>
                <Button variant="outlined" component="label" disabled={uploading}>
                  Choose Attachment ({formatExtensionLabels(submitAllowedExts)})
                  <input
                    type="file"
                    hidden
                    accept={buildAcceptAttribute(submitAllowedExts)}
                    onChange={handleFileChange}
                    data-testid="document-file-input"
                  />
                </Button>
                <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>
                  {selectedFile
                    ? `Selected: ${selectedFile.name} (${formatBytes(selectedFile.size)})`
                    : `Allowed formats: ${formatExtensionLabels(submitAllowedExts)} (max ${formatBytes(DEFAULT_MAX_UPLOAD_BYTES)})`}
                </Typography>
              </Box>

              {uploading && (
                <Box data-testid="upload-progress-container">
                  <Typography variant="caption" color="text.secondary">
                    Uploading document... {uploadProgress}%
                  </Typography>
                  <LinearProgress
                    variant="determinate"
                    value={uploadProgress}
                    sx={{ mt: 0.5 }}
                  />
                </Box>
              )}
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setSubmitOpen(false)} disabled={uploading}>
              Cancel
            </Button>
            <Button
              type="submit"
              variant="contained"
              disabled={uploading || activeDocTypes.length === 0}
            >
              {uploading ? 'Submitting...' : 'Upload & Submit'}
            </Button>
          </DialogActions>
        </Box>
      </Dialog>

      {/* Document Details & Approval Timeline Modal */}
      <Dialog
        open={detailOpen}
        onClose={() => setDetailOpen(false)}
        maxWidth="md"
        fullWidth
      >
        <DialogTitle>Document Details &amp; Approval Progress</DialogTitle>
        <DialogContent dividers>
          {detailLoading ? (
            <Box sx={{ display: 'flex', justifyContent: 'center', py: 4 }}>
              <CircularProgress />
            </Box>
          ) : detailError ? (
            <Alert severity="error">{detailError}</Alert>
          ) : selectedDocument ? (
            <Stack spacing={3}>
              <Box>
                <Stack direction="row" spacing={1.5} alignItems="center" sx={{ mb: 1 }}>
                  <Typography variant="h6" fontWeight={700}>
                    {selectedDocument.title}
                  </Typography>
                  <StatusBadge status={selectedDocument.status} />
                  <Chip
                    label={selectedDocument.documentTypeName || selectedDocument.documentTypeCode}
                    size="small"
                    variant="outlined"
                  />
                </Stack>
                {selectedDocument.description && (
                  <Typography variant="body2" color="text.secondary" sx={{ mb: 1.5 }}>
                    {selectedDocument.description}
                  </Typography>
                )}
                <Stack direction="row" spacing={2} alignItems="center">
                  <Typography variant="body2">
                    Attachment: <strong>{selectedDocument.originalFilename}</strong> (
                    {formatBytes(selectedDocument.fileSize)})
                  </Typography>
                  <Button
                    size="small"
                    variant="outlined"
                    onClick={() =>
                      handleDownloadAttachment(
                        selectedDocument.id,
                        selectedDocument.originalFilename
                      )
                    }
                  >
                    Download Attachment
                  </Button>
                </Stack>
              </Box>

              <Divider />

              <DocumentTrackingTimeline document={selectedDocument} />
            </Stack>
          ) : null}
        </DialogContent>
        <DialogActions>
          {selectedDocument?.status === 'REJECTED' && (
            <Button
              variant="contained"
              color="warning"
              onClick={() => handleOpenEditResubmit(selectedDocument)}
            >
              Edit &amp; Resubmit
            </Button>
          )}
          <Button onClick={() => setDetailOpen(false)}>Close</Button>
        </DialogActions>
      </Dialog>

      {/* Edit & Resubmit Rejected Document Modal */}
      <Dialog
        open={Boolean(editTarget)}
        onClose={() => !resubmitting && setEditTarget(null)}
        maxWidth="sm"
        fullWidth
      >
        <DialogTitle>Edit &amp; Resubmit Rejected Document</DialogTitle>
        <Box component="form" onSubmit={handleResubmitDocument} noValidate>
          <DialogContent>
            {extractLatestRejectionComment(editTarget) && (
              <Alert severity="warning" sx={{ mb: 2 }}>
                <strong>Rejection reason:</strong> {extractLatestRejectionComment(editTarget)}
              </Alert>
            )}

            {editError && (
              <Alert severity="error" sx={{ mb: 2 }}>
                {editError}
              </Alert>
            )}

            <Stack spacing={2.5} sx={{ mt: 1 }}>
              <TextField
                label="Document Title"
                value={editForm.title}
                onChange={(e) => setEditForm({ ...editForm, title: e.target.value })}
                required
                fullWidth
                disabled={resubmitting}
              />

              <FormControl fullWidth required disabled={resubmitting || activeDocTypes.length === 0}>
                <InputLabel id="resubmit-doc-type-label">Document Type</InputLabel>
                <Select
                  labelId="resubmit-doc-type-label"
                  id="resubmit-doc-type-select"
                  label="Document Type"
                  value={editForm.documentTypeCode}
                  onChange={(e) => handleEditTypeChange(e.target.value)}
                >
                  {activeDocTypes.map((dt) => (
                    <MenuItem key={dt.code} value={dt.code}>
                      {dt.name} ({dt.code})
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>

              <TextField
                label="Description"
                value={editForm.description}
                onChange={(e) => setEditForm({ ...editForm, description: e.target.value })}
                multiline
                rows={3}
                fullWidth
                disabled={resubmitting}
              />

              <Box>
                <Button variant="outlined" component="label" disabled={resubmitting}>
                  Replace Attachment ({formatExtensionLabels(editAllowedExts)})
                  <input
                    type="file"
                    hidden
                    accept={buildAcceptAttribute(editAllowedExts)}
                    onChange={handleEditFileChange}
                    data-testid="resubmit-file-input"
                  />
                </Button>
                <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>
                  {editFile
                    ? `Replacement selected: ${editFile.name} (${formatBytes(editFile.size)})`
                    : `Current attachment: ${editTarget?.originalFilename || 'None'} (kept unless replaced; allowed: ${formatExtensionLabels(editAllowedExts)})`}
                </Typography>
              </Box>

              {resubmitting && (
                <Box>
                  <Typography variant="caption" color="text.secondary">
                    Resubmitting document... {resubmitProgress}%
                  </Typography>
                  <LinearProgress
                    variant="determinate"
                    value={resubmitProgress}
                    sx={{ mt: 0.5 }}
                  />
                </Box>
              )}
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setEditTarget(null)} disabled={resubmitting}>
              Cancel
            </Button>
            <Button
              type="submit"
              variant="contained"
              color="warning"
              disabled={resubmitting || activeDocTypes.length === 0}
            >
              {resubmitting ? 'Resubmitting...' : 'Resubmit Document'}
            </Button>
          </DialogActions>
        </Box>
      </Dialog>
    </Container>
  );
}
