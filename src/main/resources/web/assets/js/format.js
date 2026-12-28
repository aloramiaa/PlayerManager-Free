const numberFormat = new Intl.NumberFormat();

const dateFormat = new Intl.DateTimeFormat(undefined, {
  month: 'short',
  day: 'numeric',
  year: 'numeric',
});

const dateTimeFormat = new Intl.DateTimeFormat(undefined, {
  month: 'short',
  day: 'numeric',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
});

export function formatNumber(value) {
  return numberFormat.format(Number(value) || 0);
}

export function formatPlaytime(totalSeconds) {
  const seconds = Math.max(0, Math.floor(Number(totalSeconds) || 0));
  if (seconds === 0) {
    return '0m';
  }
  if (seconds < 60) {
    return '<1m';
  }
  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  if (days > 0) {
    return hours > 0 ? `${days}d ${hours}h` : `${days}d`;
  }
  if (hours > 0) {
    return minutes > 0 ? `${hours}h ${minutes}m` : `${hours}h`;
  }
  return `${minutes}m`;
}

export function formatUptime(totalSeconds) {
  const seconds = Math.max(0, Math.floor(Number(totalSeconds) || 0));
  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  const secs = seconds % 60;
  if (days > 0) {
    return `${days}d ${hours}h`;
  }
  if (hours > 0) {
    return `${hours}h ${minutes}m`;
  }
  if (minutes > 0) {
    return `${minutes}m ${secs}s`;
  }
  return `${secs}s`;
}

export function formatDate(timestamp) {
  if (!timestamp) {
    return null;
  }
  return dateFormat.format(new Date(timestamp));
}

export function formatDateTime(timestamp) {
  if (!timestamp) {
    return null;
  }
  return dateTimeFormat.format(new Date(timestamp));
}

export function relativeTime(timestamp, now = Date.now()) {
  if (!timestamp) {
    return null;
  }
  const diff = now - timestamp;
  const future = diff < 0;
  const seconds = Math.floor(Math.abs(diff) / 1000);
  if (!future && seconds < 45) {
    return 'just now';
  }
  const units = [
    ['year', 31536000],
    ['month', 2592000],
    ['week', 604800],
    ['day', 86400],
    ['hour', 3600],
    ['minute', 60],
  ];
  for (const [unit, size] of units) {
    if (seconds >= size) {
      const amount = Math.floor(seconds / size);
      return new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' }).format(future ? amount : -amount, unit);
    }
  }
  return future ? 'in a moment' : 'just now';
}

export function shortUuid(uuid) {
  if (!uuid || uuid.length < 12) {
    return uuid || '';
  }
  return `${uuid.slice(0, 8)}…${uuid.slice(-4)}`;
}

export function pingQuality(ping) {
  const value = Number(ping) || 0;
  if (value <= 60) {
    return { label: 'Good', tone: 'good' };
  }
  if (value <= 120) {
    return { label: 'Fair', tone: 'fair' };
  }
  return { label: 'High', tone: 'high' };
}

export function isUuid(value) {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(String(value || ''));
}
