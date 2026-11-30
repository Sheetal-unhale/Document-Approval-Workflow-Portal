import React, { useCallback, useEffect, useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import {
  Alert,
  Box,
  Button,
  Chip,
  CircularProgress,
  Container,
  Grid,
  Paper,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tabs,
  Typography,
} from '@mui/material';
import axiosClient, { extractApiError } from '../api/axiosClient';
import StatusBadge from '../components/StatusBadge';

function formatDate(isoString) {
  if (!isoString) return '—';
  try {
    return new Date(isoString).toLocaleString();
  } catch {
    return isoString;
  }
}

function StatCard({ label, value, color = 'primary.main', testId }) {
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

export default function ApproverDashboardPage() {
  const [dashboard, setDashboard] = useState(null);
  const [pendingTasks, setPendingTasks] = useState([]);
  const [historyTasks, setHistoryTasks] = useState([]);
  const [activeTab, setActiveTab] = useState(0);
  const [loading, setLoading] = useState(true);
  const [pageError, setPageError] = useState('');

  const loadApproverData = useCallback(async () => {
    setLoading(true);
    setPageError('');
    try {
      const [dashRes, pendingRes, historyRes] = await Promise.all([
        axiosClient.get('/approvals/dashboard'),
        axiosClient.get('/approvals/pending?page=0&size=50'),
        axiosClient.get('/approvals/history?page=0&size=50'),
      ]);
      setDashboard(dashRes.data);
      setPendingTasks(pendingRes.data?.content || []);
      setHistoryTasks(historyRes.data?.content || []);
    } catch (err) {
      setPageError(extractApiError(err, 'Failed to load Approver dashboard').message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadApproverData();
  }, [loadApproverData]);

  const displayedTasks = activeTab === 0 ? pendingTasks : historyTasks;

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
            Approver Task Queue
          </Typography>
          <Typography variant="body2" color="text.secondary">
            Review and act on sequential approval requests assigned specifically to your account.
          </Typography>
        </Box>
        <Button variant="outlined" onClick={loadApproverData} disabled={loading}>
          Refresh
        </Button>
      </Stack>

      {pageError && (
        <Alert severity="error" sx={{ mb: 3 }} onClose={() => setPageError('')} aria-live="polite">
          {pageError}
        </Alert>
      )}

      {loading ? (
        <Box
          sx={{ display: 'flex', justifyContent: 'center', py: 8 }}
          data-testid="approver-loading"
        >
          <CircularProgress />
        </Box>
      ) : (
        <>
          {/* Approver Dashboard Summary Cards */}
          <Grid container spacing={2.5} sx={{ mb: 4 }}>
            <Grid item xs={12} sm={4}>
              <StatCard
                label="My Pending Tasks"
                value={dashboard?.pendingTasks ?? 0}
                color="warning.main"
                testId="approver-pending-count"
              />
            </Grid>
            <Grid item xs={12} sm={4}>
              <StatCard
                label="My Approved Tasks"
                value={dashboard?.approvedTasks ?? 0}
                color="success.main"
                testId="approver-approved-count"
              />
            </Grid>
            <Grid item xs={12} sm={4}>
              <StatCard
                label="My Rejected Tasks"
                value={dashboard?.rejectedTasks ?? 0}
                color="error.main"
                testId="approver-rejected-count"
              />
            </Grid>
          </Grid>

          {/* Pending vs History Tabs & Task Table */}
          <Paper sx={{ p: 3 }} elevation={1}>
            <Tabs
              value={activeTab}
              onChange={(_, nextVal) => setActiveTab(nextVal)}
              sx={{ mb: 2, borderBottom: 1, borderColor: 'divider' }}
            >
              <Tab label={`Pending Tasks (${pendingTasks.length})`} />
              <Tab label={`My Review History (${historyTasks.length})`} />
            </Tabs>

            {displayedTasks.length === 0 ? (
              <Alert severity="info">
                {activeTab === 0
                  ? 'No pending approval tasks are currently assigned to you.'
                  : 'You have no completed approval history yet.'}
              </Alert>
            ) : (
              <TableContainer>
                <Table size="small" aria-label="Approver task queue">
                  <TableHead>
                    <TableRow>
                      <TableCell>Document Title</TableCell>
                      <TableCell>Document Type</TableCell>
                      <TableCell>Submitter</TableCell>
                      <TableCell>Submitted Date</TableCell>
                      <TableCell>Approval Level</TableCell>
                      <TableCell>Task Status</TableCell>
                      <TableCell align="right">Action</TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {displayedTasks.map((task) => (
                      <TableRow key={task.id}>
                        <TableCell sx={{ fontWeight: 600 }}>{task.documentTitle}</TableCell>
                        <TableCell>
                          <Chip
                            label={task.documentTypeName || task.documentTypeCode}
                            size="small"
                            variant="outlined"
                          />
                        </TableCell>
                        <TableCell>
                          <Typography variant="body2">{task.submittedByFullName}</Typography>
                          <Typography variant="caption" color="text.secondary">
                            {task.submittedByEmail}
                          </Typography>
                        </TableCell>
                        <TableCell>{formatDate(task.documentSubmittedAt)}</TableCell>
                        <TableCell>
                          <Chip
                            label={`Level ${task.stepOrder}`}
                            size="small"
                            color="primary"
                            variant="outlined"
                          />
                        </TableCell>
                        <TableCell>
                          <StatusBadge status={task.status} />
                        </TableCell>
                        <TableCell align="right">
                          <Button
                            size="small"
                            variant={task.status === 'PENDING' ? 'contained' : 'outlined'}
                            component={RouterLink}
                            to={`/approver/tasks/${task.id}`}
                          >
                            {task.status === 'PENDING' ? 'Review Document' : 'View Review'}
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
    </Container>
  );
}
