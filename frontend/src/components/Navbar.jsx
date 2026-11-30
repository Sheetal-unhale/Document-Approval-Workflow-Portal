import React from 'react';
import { Link as RouterLink, useNavigate } from 'react-router-dom';
import {
  AppBar,
  Box,
  Button,
  Chip,
  IconButton,
  Stack,
  Toolbar,
  Typography,
} from '@mui/material';
import MenuIcon from '@mui/icons-material/Menu';
import { getRoleHomePath, useAuth } from '../context/AuthContext';
import NotificationBellMenu from './NotificationBellMenu';

export default function Navbar({ onMenuToggle, showMenuToggle = false }) {
  const { user, isAuthenticated, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = async () => {
    await logout();
    navigate('/login', { replace: true });
  };

  return (
    <AppBar position="sticky" sx={{ zIndex: (theme) => theme.zIndex.drawer + 1 }}>
      <Toolbar sx={{ gap: 1, flexWrap: { xs: 'wrap', sm: 'nowrap' }, py: { xs: 0.5, sm: 0 } }}>
        {isAuthenticated && showMenuToggle && (
          <IconButton
            color="inherit"
            edge="start"
            onClick={onMenuToggle}
            aria-label="Open navigation menu"
            sx={{ mr: 1, display: { md: 'none' } }}
          >
            <MenuIcon />
          </IconButton>
        )}

        <Typography
          variant="h6"
          component={RouterLink}
          to={isAuthenticated ? getRoleHomePath(user) : '/login'}
          sx={{
            flexGrow: 1,
            color: 'inherit',
            textDecoration: 'none',
            fontWeight: 600,
            fontSize: { xs: '1rem', sm: '1.25rem' },
          }}
        >
          Document Approval Workflow Portal
        </Typography>

        {isAuthenticated ? (
          <Stack
            direction="row"
            spacing={1.25}
            alignItems="center"
            sx={{ flexWrap: 'wrap', justifyContent: 'flex-end' }}
          >
            <Box sx={{ textAlign: 'right', mr: 0.5, display: { xs: 'none', sm: 'block' } }}>
              <Typography variant="body2" sx={{ fontWeight: 600 }}>
                {user.fullName}
              </Typography>
              <Typography variant="caption" sx={{ opacity: 0.85 }}>
                {user.email}
              </Typography>
            </Box>
            {(user.roles || []).map((role) => (
              <Chip
                key={role}
                label={role}
                size="small"
                color="secondary"
                sx={{ fontWeight: 600, color: '#fff' }}
              />
            ))}
            <NotificationBellMenu />
            <Button
              color="inherit"
              variant="outlined"
              size="small"
              onClick={handleLogout}
              sx={{ borderColor: 'rgba(255,255,255,0.6)' }}
            >
              Logout
            </Button>
          </Stack>
        ) : (
          <Stack direction="row" spacing={1}>
            <Button color="inherit" component={RouterLink} to="/login">
              Login
            </Button>
            <Button
              color="inherit"
              variant="outlined"
              component={RouterLink}
              to="/signup"
              sx={{ borderColor: 'rgba(255,255,255,0.6)' }}
            >
              Sign Up
            </Button>
          </Stack>
        )}
      </Toolbar>
    </AppBar>
  );
}
