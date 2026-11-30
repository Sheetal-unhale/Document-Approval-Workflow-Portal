import React, { useCallback, useEffect, useState } from 'react';
import {
  Badge,
  Box,
  Button,
  Chip,
  Divider,
  Popover,
  Stack,
  Typography,
} from '@mui/material';
import axiosClient from '../api/axiosClient';

function formatTimestamp(iso) {
  if (!iso) return '';
  try {
    return new Date(iso).toLocaleString();
  } catch {
    return iso;
  }
}

function notifColor(type) {
  if (type === 'DOCUMENT_APPROVED') return 'success';
  if (type === 'DOCUMENT_REJECTED') return 'error';
  return 'warning';
}

export default function NotificationBellMenu() {
  const [anchorEl, setAnchorEl] = useState(null);
  const [unreadCount, setUnreadCount] = useState(0);
  const [notifications, setNotifications] = useState([]);

  const fetchNotifications = useCallback(async () => {
    try {
      const res = await axiosClient.get('/notifications');
      if (res?.data && Array.isArray(res.data.notifications)) {
        setNotifications(res.data.notifications);
        setUnreadCount(res.data.unreadCount ?? 0);
      }
    } catch {
      // Non-blocking notification poll
    }
  }, []);

  useEffect(() => {
    fetchNotifications();
  }, [fetchNotifications]);

  const handleOpen = (e) => {
    setAnchorEl(e.currentTarget);
    fetchNotifications();
  };

  const handleClose = () => setAnchorEl(null);

  const handleMarkRead = async (id) => {
    try {
      await axiosClient.patch(`/notifications/${id}/read`);
      await fetchNotifications();
    } catch {
      // Ignore error
    }
  };

  const handleMarkAllRead = async () => {
    try {
      const res = await axiosClient.post('/notifications/read-all');
      if (res?.data && Array.isArray(res.data.notifications)) {
        setNotifications(res.data.notifications);
        setUnreadCount(res.data.unreadCount ?? 0);
      }
    } catch {
      // Ignore error
    }
  };

  return (
    <>
      <Badge badgeContent={unreadCount} color="error" data-testid="notification-unread-badge">
        <Button
          color="inherit"
          size="small"
          variant="outlined"
          onClick={handleOpen}
          sx={{ borderColor: 'rgba(255,255,255,0.6)' }}
        >
          Notifications
        </Button>
      </Badge>

      <Popover
        open={Boolean(anchorEl)}
        anchorEl={anchorEl}
        onClose={handleClose}
        anchorOrigin={{ vertical: 'bottom', horizontal: 'right' }}
        transformOrigin={{ vertical: 'top', horizontal: 'right' }}
      >
        <Box sx={{ width: 360, maxHeight: 440, p: 2, overflowY: 'auto' }}>
          <Stack
            direction="row"
            justifyContent="space-between"
            alignItems="center"
            sx={{ mb: 1.5 }}
          >
            <Typography variant="subtitle1" fontWeight={700}>
              In-App Notifications ({unreadCount} unread)
            </Typography>
            <Stack direction="row" spacing={0.5}>
              {unreadCount > 0 && (
                <Button size="small" onClick={handleMarkAllRead}>
                  Mark All Read
                </Button>
              )}
              <Button size="small" onClick={handleClose}>
                Close Notifications
              </Button>
            </Stack>
          </Stack>
          <Divider sx={{ mb: 1.5 }} />

          {notifications.length === 0 ? (
            <Typography variant="body2" color="text.secondary">
              No notifications yet.
            </Typography>
          ) : (
            <Stack spacing={1.5}>
              {notifications.map((n) => (
                <Box
                  key={n.id}
                  sx={{
                    p: 1.5,
                    borderRadius: 1,
                    bgcolor: n.read ? 'transparent' : 'rgba(21, 101, 192, 0.06)',
                    border: '1px solid',
                    borderColor: 'divider',
                  }}
                >
                  <Stack
                    direction="row"
                    justifyContent="space-between"
                    alignItems="center"
                    sx={{ mb: 0.5 }}
                  >
                    <Chip label={n.type} size="small" color={notifColor(n.type)} />
                    {!n.read && (
                      <Button size="small" onClick={() => handleMarkRead(n.id)}>
                        Mark Read
                      </Button>
                    )}
                  </Stack>
                  <Typography variant="body2" fontWeight={600}>
                    {n.title}
                  </Typography>
                  <Typography variant="body2" color="text.secondary">
                    {n.message}
                  </Typography>
                  <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.5 }}>
                    {formatTimestamp(n.createdAt)}
                  </Typography>
                </Box>
              ))}
            </Stack>
          )}
        </Box>
      </Popover>
    </>
  );
}
