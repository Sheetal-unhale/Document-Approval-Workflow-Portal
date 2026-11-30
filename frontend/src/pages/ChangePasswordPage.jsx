import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Alert,
  Box,
  Button,
  CircularProgress,
  Container,
  Paper,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { getRoleHomePath, useAuth } from '../context/AuthContext';

const PASSWORD_POLICY_REGEX = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,100}$/;

export default function ChangePasswordPage() {
  const { user, changePassword, authError, clearError } = useAuth();
  const navigate = useNavigate();

  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [localError, setLocalError] = useState('');

  const handleSubmit = async (e) => {
    e.preventDefault();
    clearError();
    setLocalError('');

    if (!currentPassword || !newPassword || !confirmPassword) {
      setLocalError('Current password, new password, and confirmation are required');
      return;
    }

    if (!PASSWORD_POLICY_REGEX.test(newPassword)) {
      setLocalError(
        'New password must be at least 8 characters and include uppercase, lowercase, and a digit'
      );
      return;
    }

    if (newPassword === currentPassword) {
      setLocalError('New password must be different from your current password');
      return;
    }

    if (newPassword !== confirmPassword) {
      setLocalError('New password and confirmation do not match');
      return;
    }

    setSubmitting(true);
    try {
      const result = await changePassword(currentPassword, newPassword);
      if (result.ok) {
        navigate(getRoleHomePath(result.user), { replace: true });
      }
    } finally {
      setSubmitting(false);
    }
  };

  const errorMessage = localError || authError?.message;

  return (
    <Container maxWidth="xs" sx={{ py: 6 }}>
      <Paper elevation={2} sx={{ p: 4 }}>
        <Typography variant="h5" component="h1" gutterBottom fontWeight={700}>
          Change Password
        </Typography>

        {user?.mustChangePassword ? (
          <Alert severity="warning" sx={{ mb: 2.5 }} aria-live="polite">
            Your account is using initial administrator-provisioned credentials. Normal task actions
            are disabled until you set a new personal password.
          </Alert>
        ) : (
          <Typography variant="body2" color="text.secondary" sx={{ mb: 2.5 }}>
            Update the password for <strong>{user?.email}</strong>.
          </Typography>
        )}

        {errorMessage && (
          <Alert severity="error" sx={{ mb: 2 }} aria-live="polite">
            {errorMessage}
          </Alert>
        )}

        <Box component="form" onSubmit={handleSubmit} noValidate>
          <Stack spacing={2.25}>
            <TextField
              label="Current Password"
              type="password"
              value={currentPassword}
              onChange={(e) => setCurrentPassword(e.target.value)}
              required
              fullWidth
              autoComplete="current-password"
              error={Boolean(authError?.fieldErrors?.currentPassword)}
              helperText={authError?.fieldErrors?.currentPassword}
            />
            <TextField
              label="New Password"
              type="password"
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
              required
              fullWidth
              autoComplete="new-password"
              error={Boolean(authError?.fieldErrors?.newPassword)}
              helperText={
                authError?.fieldErrors?.newPassword ||
                'At least 8 characters with uppercase, lowercase, and a number'
              }
            />
            <TextField
              label="Confirm New Password"
              type="password"
              value={confirmPassword}
              onChange={(e) => setConfirmPassword(e.target.value)}
              required
              fullWidth
              autoComplete="new-password"
            />
            <Button
              type="submit"
              variant="contained"
              size="large"
              disabled={submitting}
              fullWidth
            >
              {submitting ? <CircularProgress size={22} color="inherit" /> : 'Update Password'}
            </Button>
          </Stack>
        </Box>
      </Paper>
    </Container>
  );
}
