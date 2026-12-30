import { api } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { openDialog } from '../modal.js';
import { can } from './moderation-ui.js';

const VIEW_PERMISSION = 'playermanager.moderation.view';

export function mountReports(root, ctx) {
  const account = ctx.state.session?.account;
  const canView = can(account, VIEW_PERMISSION);

  let disposed = false;
  let reports = [];
  let status = 'OPEN';
  let page = 1;
  let pageSize = 25;
  let total = 0;
  let totalPages = 1;
  let loading = true;
  let error = null;

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Moderation</span>
        <h1>Reports</h1>
        <p>Player reports filed in-game.</p>
      </div>
      <div class="page-head__actions">
        <select id="report-status" class="input input--sm">
          <option value="OPEN">Open</option>
          <option value="RESOLVED">Resolved</option>
          <option value="all">All</option>
        </select>
      </div>
    </div>
    <section class="panel" aria-labelledby="reports-heading">
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="reports-heading">Report Inbox</h2>
          <p class="panel__subtitle" id="reports-subtitle">Loading reports…</p>
        </div>
      </header>
      <div id="reports-body"></div>
      <footer class="panel__footer" id="reports-pagination"></footer>
    </section>
  `;

  const statusSelect = root.querySelector('#report-status');
  const reportsBody = root.querySelector('#reports-body');
  const reportsSubtitle = root.querySelector('#reports-subtitle');
  const pagination = root.querySelector('#reports-pagination');

  const renderReports = () => {
    if (!canView) {
      reportsBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('lock', 24)}</span><h3>Access required</h3><p>You need the ${escapeHtml(VIEW_PERMISSION)} permission.</p></div>`;
      reportsSubtitle.textContent = 'Access required.';
      pagination.innerHTML = '';
      return;
    }
    if (loading && !reports.length) {
      reportsBody.innerHTML = '<div class="skeleton-list"><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div></div>';
      reportsSubtitle.textContent = 'Loading reports…';
      return;
    }
    if (error && !reports.length) {
      reportsBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('alert', 24)}</span><h3>Could not load reports</h3><p>${escapeHtml(error)}</p><button type="button" class="btn btn--secondary btn--sm" data-action="retry">${icon('refresh', 14)}<span>Try again</span></button></div>`;
      reportsSubtitle.textContent = 'Could not load reports';
      return;
    }
    if (reports.length === 0) {
      reportsBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('check', 24)}</span><h3>No ${status === 'all' ? '' : status.toLowerCase() + ' '}reports</h3><p>${status === 'OPEN' ? 'All reports have been resolved.' : 'No reports match this filter.'}</p></div>`;
      reportsSubtitle.textContent = `0 reports`;
      pagination.innerHTML = '';
      return;
    }

    reportsSubtitle.textContent = `${total} report${total === 1 ? '' : 's'} · page ${page} of ${totalPages}`;

    reportsBody.innerHTML = reports.map((report) => `
      <div class="report-row ${report.status === 'OPEN' ? 'report-row--open' : ''}" data-report-id="${report.id}">
        <div class="report-row__main">
          <div class="report-row__header">
            <strong>${escapeHtml(report.reporterName)}</strong>
            <span class="report-row__arrow">→</span>
            <strong>${escapeHtml(report.targetName)}</strong>
            <span class="pill pill--${report.status === 'OPEN' ? 'danger' : 'neutral'} pill--sm">${escapeHtml(report.status.toLowerCase())}</span>
          </div>
          <p class="report-row__reason">${escapeHtml(report.reason)}</p>
          <span class="report-row__time" title="${escapeHtml(formatDateTime(report.createdAt) || '')}">${escapeHtml(relativeTime(report.createdAt) || '')}</span>
        </div>
        ${report.status === 'OPEN' && canView ? `<div class="report-row__actions"><button type="button" class="btn btn--primary btn--sm" data-action="resolve" data-id="${report.id}">${icon('check', 14)}<span>Resolve</span></button></div>` : ''}
      </div>
    `).join('');

    if (totalPages > 1) {
      pagination.innerHTML = `
        <button type="button" class="btn btn--ghost btn--sm" data-action="prev" ${page <= 1 ? 'disabled' : ''}>${icon('chevron-left', 14)}<span>Previous</span></button>
        <span class="pagination-info">Page ${page} of ${totalPages}</span>
        <button type="button" class="btn btn--ghost btn--sm" data-action="next" ${page >= totalPages ? 'disabled' : ''}><span>Next</span>${icon('chevron-right', 14)}</button>
      `;
    } else {
      pagination.innerHTML = '';
    }
  };

  const load = async () => {
    if (!canView) {
      loading = false;
      renderReports();
      return;
    }
    loading = true;
    error = null;
    renderReports();
    try {
      const data = await api.reports({ status, page, pageSize });
      if (disposed) return;
      reports = data.items || [];
      total = data.total || 0;
      totalPages = data.totalPages || 1;
      loading = false;
      renderReports();
    } catch (err) {
      if (disposed) return;
      loading = false;
      error = err.message;
      renderReports();
    }
  };

  const resolveReport = (id) => {
    openDialog({
      title: 'Resolve report',
      confirmLabel: 'Resolve',
      bodyHtml: '<p class="modal-paragraph">Mark this report as resolved? The reporter and target will not be notified.</p>',
      onSubmit: async () => {
        try {
          await api.resolveReport(id);
          toast('Report resolved.', 'success');
          load();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const onChange = (event) => {
    if (event.target === statusSelect) {
      status = statusSelect.value;
      page = 1;
      load();
    }
  };

  const onClick = (event) => {
    const target = event.target.closest('[data-action]');
    if (!target) return;
    const action = target.dataset.action;
    const id = target.dataset.id ? Number(target.dataset.id) : null;

    if (action === 'retry') {
      load();
    } else if (action === 'resolve') {
      resolveReport(id);
    } else if (action === 'prev' && page > 1) {
      page--;
      load();
    } else if (action === 'next' && page < totalPages) {
      page++;
      load();
    }
  };

  statusSelect.addEventListener('change', onChange);
  root.addEventListener('click', onClick);
  load();

  return () => {
    disposed = true;
    statusSelect.removeEventListener('change', onChange);
    root.removeEventListener('click', onClick);
  };
}