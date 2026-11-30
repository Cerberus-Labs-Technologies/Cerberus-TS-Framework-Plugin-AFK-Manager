export async function mount(root, api) {
  const abort = new AbortController();
  let timer, busy = false;
  root.innerHTML = `
    <section class="afk-page" aria-labelledby="afk-title">
      <header><div><p class="afk-eyebrow">Cerberus Labs</p><h2 id="afk-title">AFK-Manager</h2>
        <p>Automatisch verschieben. Zum vorherigen Channel zurückkehren.</p></div>
        <button type="button" data-reload>Konfiguration neu laden</button></header>
      <p data-error role="alert" hidden></p><p data-message role="status" aria-live="polite"></p>
      <div class="afk-metrics">
        <article><h3>Status</h3><p data-state>Wird geladen …</p></article>
        <article><h3>AFK-Channel</h3><p data-channel>—</p></article>
        <article><h3>Verwaltete AFK-Clients</h3><p data-count>—</p></article>
        <article><h3>Letzte Prüfung</h3><p data-checked>—</p></article>
      </div>
      <section class="afk-panel"><h3>Aktive Regeln</h3><ul data-rules></ul>
        <p>Mit <code>!afk</code> bleibst du bis zu <code>!back</code> oder einem manuellen Channelwechsel im AFK-Channel.
        Automatisch verschobene Clients können bei erneuter Aktivität zurückkehren.</p></section>
      <section class="afk-panel"><h3>Vom Plugin verschobene Clients</h3>
        <p data-empty>Zurzeit hat das Plugin keine Clients im AFK-Channel.</p>
        <div class="afk-table-wrap"><table hidden><caption class="afk-sr">Verwaltete AFK-Sitzungen</caption>
          <thead><tr><th scope="col">Client</th><th scope="col">Grund</th><th scope="col">Vorheriger Channel</th><th scope="col">AFK seit</th></tr></thead><tbody></tbody></table></div>
      </section>
      <footer>Regeln in <code>data/plugins/afk-manager/config.yml</code> bearbeiten und anschließend neu laden.
        Framework-Medienbots sind automatisch ausgenommen. Externe Bots über ihre UID oder Servergruppe ausnehmen.</footer>
    </section>`;
  const find = selector => root.querySelector(selector);
  const date = value => value == null ? 'Noch nicht geprüft' : new Date(value).toLocaleTimeString('de-DE');
  const showError = text => { find('[data-error]').textContent = text || ''; find('[data-error]').hidden = !text; };
  function render(data) {
    find('[data-state]').textContent = !data.connected ? 'TeamSpeak getrennt' : data.enabled ? 'Aktiv' : 'Pausiert';
    find('[data-channel]').textContent = data.channelId ? `Channel ${data.channelId}` : 'Noch nicht aufgelöst';
    find('[data-count]').textContent = String(data.clients.length);
    find('[data-checked]').textContent = date(data.lastCheck);
    const settings = data.settings;
    const rules = [settings.idleSeconds ? `Inaktivität: ${Math.round(settings.idleSeconds / 60)} Minuten` : 'Inaktivitätsregel deaktiviert',
      `Abwesenheit: ${settings.moveAway ? 'aktiv' : 'aus'}`, `Ton deaktiviert: ${settings.moveOutputMuted ? 'aktiv' : 'aus'}`,
      `Automatische Rückkehr: ${settings.returnOnActivity ? 'aktiv' : 'aus'}`, `Prüfintervall: ${settings.checkIntervalSeconds} Sekunden`];
    find('[data-rules]').replaceChildren(...rules.map(text => { const item = document.createElement('li'); item.textContent = text; return item; }));
    find('tbody').replaceChildren(...data.clients.map(client => {
      const row = document.createElement('tr');
      for (const [label, value] of [['Client', client.nickname], ['Grund', client.reason], ['Vorheriger Channel', client.previousChannelId], ['AFK seit', date(client.since)]]) {
        const cell = document.createElement('td'); cell.dataset.label = label; cell.textContent = String(value); row.append(cell);
      }
      return row;
    }));
    find('table').hidden = data.clients.length === 0;
    find('[data-empty]').hidden = data.clients.length > 0;
    showError(data.error);
  }
  async function refresh(reload = false) {
    if (busy || abort.signal.aborted) return;
    busy = true; find('[data-reload]').disabled = true;
    try {
      render(await api.request(reload ? '/status/reload' : '/status', { method: reload ? 'POST' : 'GET', signal: abort.signal }));
      if (reload) find('[data-message]').textContent = 'Konfiguration geladen. Die nächste Prüfung verwendet die neuen Regeln.';
    } catch (error) {
      if (!abort.signal.aborted) showError(error.message || 'AFK-Status konnte nicht geladen werden.');
    } finally {
      busy = false;
      if (!abort.signal.aborted) find('[data-reload]').disabled = false;
    }
  }
  find('[data-reload]').addEventListener('click', () => refresh(true), { signal: abort.signal });
  await refresh();
  timer = setInterval(() => refresh(), 5000);
  return () => { clearInterval(timer); abort.abort(); root.replaceChildren(); };
}
