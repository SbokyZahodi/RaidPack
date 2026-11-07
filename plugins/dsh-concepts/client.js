/**
 * Client half of the Concepts bundle: a sidebar entry plus the main panel with the
 * concept list on the left and the Markdown editor on the right. Every read and
 * write goes through the Host store (`POST /concepts`), the same store the agent
 * tools use, so the user and the model edit one set of files.
 */
window.__ModuleLoader__.load({
  id: '@local/dsh-concepts',
  factory(require) {
    const React = require('react');
    const h = React.createElement;
    const { useCallback, useEffect, useMemo, useRef, useState } = React;

    /** Shared by the sidebar entry and the main panel it opens. */
    const PANEL_ID = 'concepts';
    /** Host route owned by this bundle. */
    const ROUTE = '/concepts';
    /** Quiet period after the last keystroke before an autosave. */
    const SAVE_DELAY_MS = 700;
    /** How often the list is re-read so agent edits appear without a reload. */
    const POLL_MS = 4000;

    const timeFormat = new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
    const dateFormat = new Intl.DateTimeFormat('ru-RU', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' });

    const messageOf = (error) => (error && error.message ? error.message : String(error));

    /** Call one Host store method. */
    async function api(method, params, signal) {
      const response = await fetch(ROUTE, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ method, ...(params || {}) }),
        ...(signal ? { signal } : {})
      });
      const data = await response.json().catch(() => ({}));
      if (!response.ok || data.ok === false) throw new Error(data && data.error ? data.error : `HTTP ${response.status}`);
      return data;
    }

    const CSS = `
.cpt-root { display:flex; flex-direction:column; width:100%; height:100%; min-height:0; box-sizing:border-box;
  padding-top: var(--dsh-frame-top-clearance, 0px); overflow:hidden;
  background: var(--dsw-alias-bg-base); color: var(--dsw-alias-label-primary);
  font-family: var(--dsh-font-family-ui, -apple-system, "Segoe UI", system-ui, sans-serif); font-size:13px; }
.cpt-top { display:flex; align-items:center; gap:8px; flex:0 0 auto; padding:7px 12px; border-bottom:1px solid var(--dsw-alias-border-l2); }
.cpt-top-title { font-size:13px; font-weight:600; letter-spacing:0.01em; }
.cpt-top-dir { flex:1 1 auto; min-width:0; font-size:11px; color:var(--dsw-alias-label-caption); overflow:hidden; text-overflow:ellipsis; white-space:nowrap; direction:rtl; text-align:left; }
.cpt-btn { flex:0 0 auto; border:1px solid var(--dsw-alias-border-l2); background:transparent; color:var(--dsw-alias-label-secondary);
  border-radius:6px; padding:3px 9px; font-size:12px; line-height:18px; cursor:pointer; font-family:inherit; }
.cpt-btn:hover { background: var(--dsw-alias-interactive-bg-hover); color: var(--dsw-alias-label-primary); }
.cpt-btn:disabled { opacity:0.5; cursor:default; }
.cpt-main { display:grid; grid-template-columns:264px minmax(0,1fr); flex:1 1 auto; min-height:0; }
.cpt-side { display:flex; flex-direction:column; min-height:0; border-right:1px solid var(--dsw-alias-border-l2); background:var(--dsw-alias-bg-layer-1); }
.cpt-side-head { display:flex; flex-direction:column; gap:6px; flex:0 0 auto; padding:8px 8px 6px; }
.cpt-field { width:100%; box-sizing:border-box; border:1px solid var(--dsw-alias-border-l2); border-radius:6px; background:var(--dsw-alias-bg-base);
  color:var(--dsw-alias-label-primary); font-family:inherit; font-size:12px; padding:4px 8px; outline:none; }
.cpt-field::placeholder { color: var(--dsw-alias-label-caption); }
.cpt-field:focus { border-color: var(--dsw-alias-brand-primary); }
.cpt-list { flex:1 1 auto; min-height:0; overflow-y:auto; padding:2px 6px 14px; }
.cpt-item { display:flex; flex-direction:column; gap:2px; padding:5px 8px; border-radius:6px; cursor:pointer; user-select:none; }
.cpt-item:hover { background: var(--dsw-alias-interactive-bg-hover); }
.cpt-item.is-active { background: var(--dsw-alias-interactive-bg-selected); }
.cpt-item-name { font-size:12.5px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.cpt-item-meta { display:flex; justify-content:space-between; gap:8px; font-size:10.5px; color:var(--dsw-alias-label-caption); }
.cpt-item-file { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.cpt-doc { display:flex; flex-direction:column; min-width:0; min-height:0; }
.cpt-doc-head { display:flex; align-items:center; gap:8px; flex:0 0 auto; padding:7px 14px; border-bottom:1px solid var(--dsw-alias-border-l2); }
.cpt-doc-name { font-size:13px; font-weight:600; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.cpt-doc-spacer { flex:1 1 auto; }
.cpt-editor { flex:1 1 auto; min-height:0; width:100%; box-sizing:border-box; resize:none; border:0; outline:none; background:transparent;
  color:var(--dsw-alias-label-primary); padding:18px 24px 32px; tab-size:2;
  font-family: var(--dsh-font-family-monospace, ui-monospace, "Cascadia Mono", Consolas, monospace);
  font-size: var(--dsh-code-font-size, 13px); line-height:1.7; }
.cpt-editor::selection { background: var(--dsw-alias-interactive-bg-selected); }
.cpt-foot { display:flex; align-items:center; gap:10px; flex:0 0 auto; padding:5px 14px; border-top:1px solid var(--dsw-alias-border-l2);
  font-size:11px; color:var(--dsw-alias-label-caption); }
.cpt-foot-spacer { flex:1 1 auto; }
.cpt-state-saving { color: var(--dsw-alias-state-warn-primary); }
.cpt-state-saved { color: var(--dsw-alias-state-success-primary); }
.cpt-state-error { color: var(--dsw-alias-state-error-primary); }
.cpt-empty { display:flex; flex:1 1 auto; align-items:center; justify-content:center; flex-direction:column; gap:8px;
  color:var(--dsw-alias-label-caption); font-size:12.5px; text-align:center; padding:24px; }
.cpt-empty-mark { font-size:26px; opacity:0.55; }
.cpt-banner { flex:0 0 auto; padding:6px 12px; font-size:12px; color:var(--dsw-alias-state-error-primary);
  border-bottom:1px solid var(--dsw-alias-border-l2); background:var(--dsw-alias-bg-layer-2); }
`;

    /** Keep the stylesheet with the panel so unmounting removes it. */
    function Styles() {
      return h('style', { 'data-dsh-concepts': '' }, CSS);
    }

    /** The sidebar glyph: a page with concept lines. */
    function ConceptsIcon({ size }) {
      const dimension = typeof size === 'string' ? size : `${typeof size === 'number' ? size : 18}px`;
      return h(
        'svg',
        {
          width: dimension,
          height: dimension,
          viewBox: '0 0 24 24',
          fill: 'none',
          stroke: 'currentColor',
          strokeWidth: 1.6,
          strokeLinecap: 'round',
          strokeLinejoin: 'round',
          'aria-hidden': 'true'
        },
        h('path', { d: 'M6.5 3.5h7l4 4v13h-11z' }),
        h('path', { d: 'M13.5 3.5v4h4' }),
        h('path', { d: 'M9 12h6' }),
        h('path', { d: 'M9 15.5h6' }),
        h('path', { d: 'M9 8.5h2.5' })
      );
    }

    /** The Concepts page: list on the left, Markdown editor on the right. */
    function ConceptsPage() {
      const [dir, setDir] = useState('');
      const [items, setItems] = useState([]);
      const [selected, setSelected] = useState('');
      const [draft, setDraft] = useState('');
      const [dirty, setDirty] = useState(false);
      const [status, setStatus] = useState({ kind: 'idle', text: '' });
      const [filter, setFilter] = useState('');
      const [nameInput, setNameInput] = useState('');
      const [busy, setBusy] = useState(false);
      const [fatal, setFatal] = useState('');

      const mounted = useRef(true);
      const selectedRef = useRef('');
      const draftRef = useRef('');
      const savedRef = useRef('');
      const docRef = useRef(null);
      const saveTimer = useRef(0);
      const loadSeq = useRef(0);

      const setSelectedName = useCallback((name) => {
        selectedRef.current = name;
        setSelected(name);
      }, []);

      const readList = useCallback(async () => {
        const data = await api('list');
        if (!mounted.current) return data;
        setDir(data.dir);
        setItems(data.items);
        setFatal('');
        return data;
      }, []);

      const openDoc = useCallback(
        async (name) => {
          const seq = ++loadSeq.current;
          setSelectedName(name);
          setStatus({ kind: 'loading', text: 'Загрузка…' });
          try {
            const data = await api('read', { name });
            if (!mounted.current || seq !== loadSeq.current) return;
            const next = { name: data.name, mtime: data.mtime, size: data.size };
            docRef.current = next;
            savedRef.current = data.content;
            draftRef.current = data.content;
            setDraft(data.content);
            setDirty(false);
            setStatus({ kind: 'idle', text: '' });
          } catch (error) {
            if (!mounted.current || seq !== loadSeq.current) return;
            docRef.current = null;
            savedRef.current = '';
            draftRef.current = '';
            setDraft('');
            setDirty(false);
            setStatus({ kind: 'error', text: messageOf(error) });
          }
        },
        [setSelectedName]
      );

      const saveNow = useCallback(async () => {
        const current = docRef.current;
        if (!current) return;
        const content = draftRef.current;
        if (content === savedRef.current) {
          setDirty(false);
          return;
        }
        const seq = loadSeq.current;
        setStatus({ kind: 'saving', text: 'Сохранение…' });
        try {
          const data = await api('write', { name: current.name, content });
          if (!mounted.current || seq !== loadSeq.current) return;
          docRef.current = { name: current.name, mtime: data.mtime, size: data.size };
          savedRef.current = content;
          setDirty(draftRef.current !== content);
          setStatus({ kind: 'saved', text: `Сохранено в ${timeFormat.format(new Date())}` });
          void readList().catch(() => {});
        } catch (error) {
          if (!mounted.current) return;
          setStatus({ kind: 'error', text: `Не сохранено: ${messageOf(error)}` });
        }
      }, [readList]);

      const scheduleSave = useCallback(() => {
        if (saveTimer.current) clearTimeout(saveTimer.current);
        saveTimer.current = setTimeout(() => {
          saveTimer.current = 0;
          void saveNow();
        }, SAVE_DELAY_MS);
      }, [saveNow]);

      // First load: the store listing, then the newest document.
      useEffect(() => {
        mounted.current = true;
        (async () => {
          try {
            const data = await readList();
            if (!mounted.current) return;
            const first = selectedRef.current || (data.items.length > 0 ? data.items[0].name : '');
            if (first) void openDoc(first);
          } catch (error) {
            if (mounted.current) setFatal(`Хранилище недоступно: ${messageOf(error)}`);
          }
        })();
        return () => {
          mounted.current = false;
          if (saveTimer.current) clearTimeout(saveTimer.current);
        };
      }, [openDoc, readList]);

      // Pick up agent writes and external edits while the panel is open.
      useEffect(() => {
        const id = setInterval(() => {
          void (async () => {
            try {
              const data = await readList();
              const current = docRef.current;
              if (!current) return;
              const remote = data.items.find((item) => item.name === current.name);
              if (!remote) return;
              const unchangedHere = draftRef.current === savedRef.current;
              if (!unchangedHere || Math.abs(remote.mtime - current.mtime) <= 1) return;
              const seq = loadSeq.current;
              const fresh = await api('read', { name: current.name });
              if (!mounted.current || seq !== loadSeq.current) return;
              const latest = docRef.current;
              if (!latest || latest.name !== fresh.name || draftRef.current !== savedRef.current) return;
              docRef.current = { name: fresh.name, mtime: fresh.mtime, size: fresh.size };
              savedRef.current = fresh.content;
              draftRef.current = fresh.content;
              setDraft(fresh.content);
              setDirty(false);
              setStatus({ kind: 'saved', text: 'Обновлено с диска' });
            } catch {
              /* a transient Host hiccup must not clear the editor */
            }
          })();
        }, POLL_MS);
        return () => clearInterval(id);
      }, [readList]);

      const onChange = (event) => {
        const value = event.target.value;
        draftRef.current = value;
        setDraft(value);
        setDirty(value !== savedRef.current);
        scheduleSave();
      };

      const onKeyDown = (event) => {
        if ((event.ctrlKey || event.metaKey) && (event.key === 's' || event.key === 'S')) {
          event.preventDefault();
          if (saveTimer.current) {
            clearTimeout(saveTimer.current);
            saveTimer.current = 0;
          }
          void saveNow();
        }
      };

      const createDoc = async () => {
        const name = nameInput.trim();
        setBusy(true);
        try {
          const data = await api('create', { name });
          setNameInput('');
          await readList();
          await openDoc(data.name);
        } catch (error) {
          setStatus({ kind: 'error', text: messageOf(error) });
        } finally {
          if (mounted.current) setBusy(false);
        }
      };

      const deleteDoc = async () => {
        const current = docRef.current;
        if (!current) return;
        const confirmed = typeof window !== 'undefined' && typeof window.confirm === 'function'
          ? window.confirm(`Удалить «${current.name}»? Файл будет удалён с диска без возможности отмены.`)
          : false;
        if (!confirmed) return;
        setBusy(true);
        try {
          await api('delete', { name: current.name });
          docRef.current = null;
          savedRef.current = '';
          draftRef.current = '';
          setDraft('');
          setDirty(false);
          setSelectedName('');
          setStatus({ kind: 'idle', text: '' });
          const data = await readList();
          if (data.items.length > 0) void openDoc(data.items[0].name);
        } catch (error) {
          setStatus({ kind: 'error', text: messageOf(error) });
        } finally {
          if (mounted.current) setBusy(false);
        }
      };

      const visible = useMemo(() => {
        const needle = filter.trim().toLowerCase();
        if (needle === '') return items;
        return items.filter((item) => `${item.name} ${item.title}`.toLowerCase().includes(needle));
      }, [items, filter]);

      const current = docRef.current;
      const words = useMemo(() => draft.trim().split(/\s+/).filter(Boolean).length, [draft]);

      return h(
        'div',
        { className: 'cpt-root' },
        h(Styles),
        h(
          'div',
          { className: 'cpt-top' },
          h('span', { className: 'cpt-top-title' }, 'Концепты'),
          h('span', { className: 'cpt-top-dir', title: dir }, dir || '—'),
          h('button', { type: 'button', className: 'cpt-btn', onClick: () => void readList().catch(() => {}), title: 'Перечитать список с диска' }, 'Обновить')
        ),
        fatal ? h('div', { className: 'cpt-banner' }, fatal) : null,
        h(
          'div',
          { className: 'cpt-main' },
          h(
            'aside',
            { className: 'cpt-side' },
            h(
              'div',
              { className: 'cpt-side-head' },
              h('input', {
                className: 'cpt-field',
                placeholder: 'Фильтр по названию',
                value: filter,
                onChange: (event) => setFilter(event.target.value)
              }),
              h('input', {
                className: 'cpt-field',
                placeholder: 'Новый документ: имя + Enter',
                value: nameInput,
                disabled: busy,
                onChange: (event) => setNameInput(event.target.value),
                onKeyDown: (event) => {
                  if (event.key === 'Enter') {
                    event.preventDefault();
                    void createDoc();
                  }
                }
              })
            ),
            h(
              'div',
              { className: 'cpt-list' },
              visible.length === 0
                ? h('div', { className: 'cpt-empty' }, h('span', null, items.length === 0 ? 'Документов пока нет.' : 'Ничего не найдено.'))
                : visible.map((item) =>
                    h(
                      'div',
                      {
                        key: item.name,
                        className: `cpt-item${item.name === selected ? ' is-active' : ''}`,
                        onClick: () => void openDoc(item.name),
                        title: item.name
                      },
                      h('span', { className: 'cpt-item-name' }, item.title),
                      h(
                        'span',
                        { className: 'cpt-item-meta' },
                        h('span', { className: 'cpt-item-file' }, item.name),
                        h('span', null, dateFormat.format(new Date(item.mtime)))
                      )
                    )
                  )
            )
          ),
          h(
            'section',
            { className: 'cpt-doc' },
            current
              ? h(
                  'div',
                  { className: 'cpt-doc-head' },
                  h('span', { className: 'cpt-doc-name' }, current.name),
                  h('span', { className: 'cpt-doc-spacer' }),
                  h('button', { type: 'button', className: 'cpt-btn', disabled: busy, onClick: () => void deleteDoc() }, 'Удалить')
                )
              : null,
            current
              ? h('textarea', {
                  className: 'cpt-editor',
                  value: draft,
                  spellCheck: true,
                  placeholder: 'Markdown-текст концепта…',
                  onChange,
                  onKeyDown
                })
              : h(
                  'div',
                  { className: 'cpt-empty' },
                  h('span', { className: 'cpt-empty-mark' }, '📝'),
                  h('span', null, 'Выберите документ слева'),
                  h('span', null, 'или создайте новый: введите имя и нажмите Enter.')
                ),
            h(
              'div',
              { className: 'cpt-foot' },
              h('span', { className: status.kind === 'error' ? 'cpt-state-error' : status.kind === 'saving' ? 'cpt-state-saving' : status.kind === 'saved' ? 'cpt-state-saved' : '' }, status.text || (dirty ? 'Не сохранено' : '')),
              h('span', { className: 'cpt-foot-spacer' }),
              h('span', null, `${words} сл.`),
              h('span', null, `${draft.length} симв.`),
              h('span', null, 'Ctrl+S — сохранить')
            )
          )
        )
      );
    }

    return {
      inject: ['slots', 'layout'],
      apply(ctx) {
        ctx.slots.inject('sidebar.panellist', () =>
          ctx.slots.register(
            {
              name: 'sidebar.panellist',
              id: PANEL_ID,
              order: 1,
              label: () => 'Концепты'
            },
            ConceptsIcon
          )
        );
        ctx.slots.inject('main', () =>
          ctx.slots.register(
            {
              name: 'main',
              key: PANEL_ID
            },
            ConceptsPage
          )
        );
      }
    };
  }
});
