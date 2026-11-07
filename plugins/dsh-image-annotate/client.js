/* Image comments for DSH Web: click an image in the conversation, pin numbered
 * comments on it, and insert the pinned comments into the composer so the model
 * knows exactly where and what to change.
 *
 * The module replaces the official image entries of the conversation slots with a
 * gallery that opens an annotatable lightbox. Annotations are addressed by
 * normalized coordinates (percent of the image box, origin top-left), so the model
 * can map them onto the image it already received. */
window.__ModuleLoader__.load({
  id: '@local/dsh-image-annotate',
  factory(require) {
    'use strict';

    const React = require('react');
    const h = React.createElement;
    const NS = 'dsh-image-annotate';
    const MAX_PINS = 24;
    const PLUGIN = '@local/dsh-image-annotate';

    /* ------------------------------------------------------------------ copy */

    const en = {
      'gallery.loading': 'Loading image',
      'gallery.open': 'Comment on this image',
      'gallery.openNamed': 'Comment on “{name}”',
      'gallery.retry': 'The image could not be loaded. Click to retry.',
      'gallery.pins': '{count}',
      'dialog.title': 'Comments on the image',
      'dialog.hint': 'Click the image to pin a comment.',
      'dialog.counter': '{index} of {total}',
      'dialog.empty': 'No comments yet. Pin one on the image.',
      'dialog.placeholder': 'What should change here?',
      'dialog.remove': 'Delete comment',
      'dialog.clear': 'Clear all',
      'dialog.close': 'Close',
      'dialog.download': 'Download PNG',
      'dialog.insert': 'Insert into message',
      'dialog.inserted': 'The comments were inserted into the composer.',
      'dialog.copied': 'The comments were copied — paste them into the message.',
      'dialog.copy': 'Copy',
      'dialog.tooMany': 'A single image accepts at most {count} comments.',
      'dialog.tip': 'The comment list is added to the message text; the model maps the coordinates onto the image above.',
      'origin.user': 'your message',
      'origin.assistant': 'the assistant message',
      'manifest.header': '[Image comments — {origin}]',
      'manifest.scale': 'Coordinates are percentages of the image width and height from the top-left corner.',
      'manifest.image': 'Image {index}{name}:',
      'manifest.pin': '{index}) x={x}%, y={y}% — {text}',
      'manifest.noText': '(no comment)',
      'common.close': 'Close',
    };

    const ru = {
      'gallery.loading': 'Изображение загружается',
      'gallery.open': 'Оставить комментарий на изображении',
      'gallery.openNamed': 'Оставить комментарий на «{name}»',
      'gallery.retry': 'Не удалось загрузить изображение. Нажмите, чтобы повторить.',
      'gallery.pins': '{count}',
      'dialog.title': 'Комментарии к изображению',
      'dialog.hint': 'Нажмите на изображение, чтобы поставить комментарий.',
      'dialog.counter': '{index} из {total}',
      'dialog.empty': 'Комментариев пока нет. Поставьте его на изображении.',
      'dialog.placeholder': 'Что здесь нужно изменить?',
      'dialog.remove': 'Удалить комментарий',
      'dialog.clear': 'Очистить всё',
      'dialog.close': 'Закрыть',
      'dialog.download': 'Скачать PNG',
      'dialog.insert': 'Вставить в сообщение',
      'dialog.inserted': 'Комментарии вставлены в поле сообщения.',
      'dialog.copied': 'Комментарии скопированы — вставьте их в сообщение.',
      'dialog.copy': 'Копировать',
      'dialog.tooMany': 'На одно изображение можно поставить не больше {count} комментариев.',
      'dialog.tip': 'Список комментариев добавляется в текст сообщения; модель сопоставляет координаты с изображением выше.',
      'origin.user': 'ваше сообщение',
      'origin.assistant': 'сообщение ассистента',
      'manifest.header': '[Комментарии к изображению — {origin}]',
      'manifest.scale': 'Координаты указаны в процентах от ширины и высоты изображения, начало отсчёта — левый верхний угол.',
      'manifest.image': 'Изображение {index}{name}:',
      'manifest.pin': '{index}) x={x}%, y={y}% — {text}',
      'manifest.noText': '(без комментария)',
      'common.close': 'Закрыть',
    };

    function detectLang() {
      const value = typeof navigator !== 'undefined' && navigator && navigator.language ? navigator.language : 'en';
      return String(value).toLowerCase().startsWith('ru') ? 'ru' : 'en';
    }

    function format(template, vars) {
      if (!vars) return template;
      return template.replace(/\{(\w+)\}/g, (whole, key) => (key in vars ? String(vars[key]) : whole));
    }

    function translator(props) {
      const lang = detectLang();
      const dict = lang === 'ru' ? ru : en;
      const provided = props && typeof props.t === 'function' ? props.t : null;
      return function t(key, vars) {
        if (provided) {
          try {
            const value = provided(key, vars);
            if (typeof value === 'string' && value !== key) return value;
          } catch (error) {
            /* fall back to the bundled dictionary */
          }
        }
        const template = dict[key];
        return format(typeof template === 'string' ? template : key, vars);
      };
    }

    function activeLang() {
      return detectLang();
    }

    /* ------------------------------------------------------------- image URLs */

    /** The durable reference of one gallery entry. The assistant position wraps
     * it as `{attachment}`, the user position hands over the descriptor itself. */
    function attachmentOf(image) {
      if (!image || typeof image !== 'object') return null;
      if (image.attachment && typeof image.attachment === 'object') return image.attachment;
      if (typeof image.attachmentId === 'string' && image.attachmentId) return image;
      return null;
    }

    /** Intrinsic size of one gallery entry, when the entry carries it. */
    function dimensionsOf(image) {
      const source = attachmentOf(image) || (image && image.preview) || null;
      if (!source) return undefined;
      const { width, height } = source;
      if (typeof width === 'number' && typeof height === 'number' && width > 0 && height > 0) return { width, height };
      return undefined;
    }

    /** DeepSeek Chat's lone-image box: long edge 240px, aspect clamped to
     * [0.25, 4] and cropped by `object-fit: cover`, never upscaled. */
    function singleFit(dimensions) {
      if (!dimensions) return { width: 240, height: 240, objectPosition: 'center' };
      const natural = dimensions.width / dimensions.height;
      const ratio = Math.min(4, Math.max(0.25, natural));
      const box = ratio >= 1
        ? { width: 240, height: 240 / ratio }
        : { width: 240 * ratio, height: 240 };
      const scale = Math.min(1, dimensions.width / box.width, dimensions.height / box.height);
      return {
        width: Math.max(1, Math.round(box.width * scale)),
        height: Math.max(1, Math.round(box.height * scale)),
        objectPosition: natural < 0.25 ? 'center top' : natural > 4 ? 'left center' : 'center',
      };
    }

    function peekUrl(load, attachment) {
      if (!attachment || !load) return null;
      try {
        return typeof load.peek === 'function' ? load.peek(attachment) || null : null;
      } catch (error) {
        return null;
      }
    }

    /** Resolve one image entry (durable attachment reference or local echo) to a URL. */
    function useImageUrl(loadImage, image) {
      const attachment = attachmentOf(image);
      const attachmentId = attachment ? attachment.attachmentId : null;
      const preview = image && image.preview ? image.preview : null;
      const previewUrl = preview && preview.url ? preview.url : null;
      const [url, setUrl] = React.useState(() => previewUrl || peekUrl(loadImage, attachment));
      const [failed, setFailed] = React.useState(false);
      const [attempt, setAttempt] = React.useState(0);

      React.useEffect(() => {
        if (!attachment || !loadImage) {
          setUrl(previewUrl);
          setFailed(false);
          return undefined;
        }
        let live = true;
        setFailed(false);
        const peeked = peekUrl(loadImage, attachment);
        setUrl((current) => peeked || current || null);
        let pending;
        try {
          pending = loadImage(attachment);
        } catch (error) {
          setFailed(true);
          return undefined;
        }
        Promise.resolve(pending)
          .then((next) => {
            if (live && typeof next === 'string' && next) setUrl(next);
          })
          .catch(() => {
            if (live) setFailed(true);
          });
        return () => {
          live = false;
        };
      }, [attachmentId, loadImage, previewUrl, attempt]);

      return {
        url: previewUrl || url,
        failed,
        retry: React.useCallback(() => setAttempt((value) => value + 1), []),
      };
    }

    function imageName(image, index) {
      const attachment = attachmentOf(image);
      if (image && image.label) return image.label;
      if (attachment && attachment.name) return attachment.name;
      if (image && image.preview && image.preview.name) return image.preview.name;
      return String(index + 1);
    }

    function imageKey(image, index) {
      const attachment = attachmentOf(image);
      if (attachment && attachment.attachmentId) return 'attachment:' + attachment.attachmentId;
      if (image && image.preview && image.preview.url) return 'preview:' + image.preview.url;
      return 'image-' + index;
    }

    /* ---------------------------------------------------------------- gallery */

    function ImageTile({ image, loadImage, t, onOpen, noteCount, variant }) {
      const { url, failed, retry } = useImageUrl(loadImage, image);
      const name = imageName(image, 0);
      const label = name ? t('gallery.openNamed', { name }) : t('gallery.open');
      const fit = variant === 'single' ? singleFit(dimensionsOf(image)) : undefined;
      const frameStyle = fit ? { width: fit.width + 'px', height: fit.height + 'px' } : undefined;

      if (failed) {
        return h(
          'button',
          {
            type: 'button',
            className: 'dshia-frame dshia-frame-error',
            'data-variant': variant,
            style: frameStyle,
            title: t('gallery.retry'),
            'aria-label': t('gallery.retry'),
            onClick: retry,
          },
          t('gallery.retry'),
        );
      }

      return h(
        'button',
        {
          type: 'button',
          className: 'dshia-frame',
          'data-variant': variant,
          style: frameStyle,
          title: label,
          'aria-label': label,
          'aria-busy': url ? undefined : true,
          onClick: onOpen,
        },
        url
          ? h('img', { src: url, alt: name, draggable: false, style: fit ? { objectPosition: fit.objectPosition } : undefined })
          : h('span', { className: 'dshia-spinner', 'aria-hidden': true }),
        noteCount > 0 ? h('span', { className: 'dshia-frame-badge', 'aria-hidden': true }, String(noteCount)) : null,
      );
    }

    /** One image group in a message: the official sizing, plus comment markers. */
    function AnnotatableImages({ role, props }) {
      const { images, loadImage, align } = props || {};
      const t = translator(props);
      const list = Array.isArray(images) ? images : [];
      const [openIndex, setOpenIndex] = React.useState(-1);
      const [notes, setNotes] = React.useState({});
      const openerRef = React.useRef(null);

      const alignEnd = align === 'end' || align === 'right';
      const variant = props && props.compact ? 'tile' : list.length > 1 ? 'tile' : 'single';

      const open = (index) => {
        openerRef.current = document.activeElement;
        setOpenIndex(index);
      };

      const close = () => {
        setOpenIndex(-1);
        const opener = openerRef.current;
        if (opener && typeof opener.focus === 'function') {
          try {
            opener.focus();
          } catch (error) {
            /* the opener may be gone */
          }
        }
      };

      const setPinsForKey = (key, pins) => {
        setNotes((current) => {
          if (pins.length === 0) {
            if (!(key in current)) return current;
            const next = { ...current };
            delete next[key];
            return next;
          }
          return { ...current, [key]: pins };
        });
      };

      if (list.length === 0) return null;

      return h(
        React.Fragment,
        null,
        h(
          'div',
          {
            className: 'dshia-gallery',
            'data-align': alignEnd ? 'end' : 'start',
          },
          list.map((image, index) =>
            h(ImageTile, {
              key: imageKey(image, index),
              image,
              loadImage,
              t,
              variant,
              noteCount: (notes[imageKey(image, index)] || []).length,
              onOpen: () => open(index),
            }),
          ),
        ),
        openIndex >= 0 && openIndex < list.length
          ? h(AnnotationDialog, {
              images: list,
              loadImage,
              index: openIndex,
              role,
              notes,
              t,
              onNavigate: setOpenIndex,
              onPins: setPinsForKey,
              onClose: close,
              inputActions: props ? props.inputActions : undefined,
            })
          : null,
      );
    }

    /* -------------------------------------------------------------- manifest */

    function numberText(value) {
      const rounded = Math.round(value * 10) / 10;
      return String(rounded);
    }

    function buildManifest({ images, notes, role, t }) {
      const groups = [];
      images.forEach((image, index) => {
        const pins = notes[imageKey(image, index)] || [];
        const kept = pins.filter((pin) => String(pin.text || '').trim() !== '');
        if (kept.length === 0) return;
        groups.push({
          index: index + 1,
          name: imageName(image, index),
          pins: kept,
        });
      });
      if (groups.length === 0) return '';
      const origin = role === 'user' ? t('origin.user') : t('origin.assistant');
      const lines = [t('manifest.header', { origin }), t('manifest.scale')];
      const multiple = groups.length > 1 || images.length > 1;
      groups.forEach((group) => {
        if (multiple) lines.push(t('manifest.image', { index: group.index, name: group.name ? ' «' + group.name + '»' : '' }));
        group.pins.forEach((pin, pinIndex) => {
          lines.push(
            t('manifest.pin', {
              index: pinIndex + 1,
              x: numberText(pin.x),
              y: numberText(pin.y),
              text: String(pin.text || '').trim() || t('manifest.noText'),
            }),
          );
        });
      });
      return lines.join('\n') + '\n';
    }

    /* --------------------------------------------------------------- drawing */

    const MARKER_FILL = '#2f6fed';
    const MARKER_TEXT = '#ffffff';

    function drawAnnotated(img, pins) {
      const width = img.naturalWidth || img.width;
      const height = img.naturalHeight || img.height;
      if (!width || !height) return null;
      const canvas = document.createElement('canvas');
      canvas.width = width;
      canvas.height = height;
      const context = canvas.getContext('2d');
      if (!context) return null;
      context.drawImage(img, 0, 0, width, height);
      const radius = Math.max(9, Math.round(Math.min(width, height) * 0.022));
      const fontSize = Math.round(radius * 1.15);
      context.font = '600 ' + fontSize + 'px system-ui, -apple-system, "Segoe UI", sans-serif';
      context.textAlign = 'center';
      context.textBaseline = 'middle';
      pins.forEach((pin, index) => {
        const x = (pin.x / 100) * width;
        const y = (pin.y / 100) * height;
        context.beginPath();
        context.arc(x, y, radius, 0, Math.PI * 2);
        context.fillStyle = MARKER_FILL;
        context.fill();
        context.lineWidth = Math.max(2, radius * 0.16);
        context.strokeStyle = MARKER_TEXT;
        context.stroke();
        context.fillStyle = MARKER_TEXT;
        context.fillText(String(index + 1), x, y + fontSize * 0.04);
      });
      return canvas;
    }

    /* ----------------------------------------------------------------- dialog */

    function AnnotationDialog({ images, loadImage, index, role, notes, t, onNavigate, onPins, onClose, inputActions }) {
      const image = images[index];
      const key = imageKey(image, index);
      const pins = notes[key] || [];
      const name = imageName(image, index);
      const { url, failed, retry } = useImageUrl(loadImage, image);
      const dialogRef = React.useRef(null);
      const figureRef = React.useRef(null);
      const imgRef = React.useRef(null);
      const textareaRefs = React.useRef(new Map());
      const [focusPin, setFocusPin] = React.useState(null);
      const [status, setStatus] = React.useState(null);
      const [busy, setBusy] = React.useState(false);

      React.useEffect(() => {
        const node = dialogRef.current;
        if (node && typeof node.focus === 'function') node.focus();
      }, []);

      React.useEffect(() => {
        if (focusPin === null) return;
        const node = textareaRefs.current.get(focusPin);
        if (node && typeof node.focus === 'function') {
          node.focus();
          setFocusPin(null);
        }
      }, [focusPin, pins.length]);

      const updatePins = (next) => onPins(key, next);

      const addPin = (event) => {
        const figure = figureRef.current;
        if (!figure) return;
        const rect = figure.getBoundingClientRect();
        if (!rect.width || !rect.height) return;
        const x = Math.min(100, Math.max(0, ((event.clientX - rect.left) / rect.width) * 100));
        const y = Math.min(100, Math.max(0, ((event.clientY - rect.top) / rect.height) * 100));
        if (pins.length >= MAX_PINS) {
          setStatus(t('dialog.tooMany', { count: MAX_PINS }));
          return;
        }
        const pin = { id: 'p' + Date.now().toString(36) + Math.random().toString(36).slice(2, 6), x: Math.round(x * 10) / 10, y: Math.round(y * 10) / 10, text: '' };
        updatePins([...pins, pin]);
        setFocusPin(pin.id);
      };

      const removePin = (id) => updatePins(pins.filter((pin) => pin.id !== id));

      const editPin = (id, text) => updatePins(pins.map((pin) => (pin.id === id ? { ...pin, text } : pin)));

      const clearPins = () => {
        updatePins([]);
        setStatus(null);
      };

      const manifest = () => buildManifest({ images, notes, role, t });

      const insert = () => {
        const text = manifest();
        if (!text) {
          setStatus(t('dialog.empty'));
          return;
        }
        const actions = inputActions;
        let inserted = false;
        if (actions && typeof actions.insertText === 'function' && typeof actions.captureInsertion === 'function') {
          for (let attempt = 0; attempt < 2 && !inserted; attempt += 1) {
            try {
              const span = actions.captureInsertion();
              inserted = actions.insertText(text, span) !== false;
            } catch (error) {
              inserted = false;
            }
          }
        }
        if (inserted) {
          setStatus(t('dialog.inserted'));
          if (typeof actions.focus === 'function') {
            try {
              actions.focus();
            } catch (error) {
              /* focus is best effort */
            }
          }
          onClose();
          return;
        }
        if (typeof navigator !== 'undefined' && navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
          navigator.clipboard.writeText(text).then(
            () => setStatus(t('dialog.copied')),
            () => setStatus(t('dialog.copy')),
          );
          return;
        }
        setStatus(t('dialog.copy'));
      };

      const download = () => {
        const img = imgRef.current;
        if (!img) return;
        setBusy(true);
        const canvas = drawAnnotated(img, pins);
        if (!canvas) {
          setBusy(false);
          return;
        }
        try {
          canvas.toBlob((blob) => {
            setBusy(false);
            if (!blob) return;
            const href = URL.createObjectURL(blob);
            const anchor = document.createElement('a');
            anchor.href = href;
            anchor.download = 'annotated-' + (index + 1) + '.png';
            document.body.appendChild(anchor);
            anchor.click();
            anchor.remove();
            setTimeout(() => URL.revokeObjectURL(href), 4000);
          }, 'image/png');
        } catch (error) {
          setBusy(false);
        }
      };

      const onKeyDown = (event) => {
        if (event.key === 'Escape') {
          event.stopPropagation();
          onClose();
        }
      };

      const closeRef = React.useRef(onClose);
      closeRef.current = onClose;
      React.useEffect(() => {
        if (typeof window === 'undefined' || !window.addEventListener) return undefined;
        const listener = (event) => {
          if (event.key === 'Escape') {
            event.stopPropagation();
            closeRef.current();
            return;
          }
          if (event.key !== 'Tab') return;
          const node = dialogRef.current;
          if (!node) return;
          const focusables = node.querySelectorAll('button, textarea, input, select, a[href], [tabindex]:not([tabindex="-1"])');
          const list = Array.prototype.filter.call(
            focusables,
            (element) => !element.disabled && element.getAttribute('aria-hidden') !== 'true' && element.tabIndex !== -1,
          );
          if (list.length === 0) return;
          const first = list[0];
          const last = list[list.length - 1];
          const active = document.activeElement;
          if (event.shiftKey && (active === first || active === node || !node.contains(active))) {
            event.preventDefault();
            last.focus();
          } else if (!event.shiftKey && (active === last || !node.contains(active))) {
            event.preventDefault();
            first.focus();
          }
        };
        window.addEventListener('keydown', listener, true);
        return () => window.removeEventListener('keydown', listener, true);
      }, []);

      const pinRows = pins.map((pin, pinIndex) =>
        h(
          'li',
          { key: pin.id, className: 'dshia-pinrow' },
          h('span', { className: 'dshia-pinrow-number' }, String(pinIndex + 1)),
          h(
            'div',
            { className: 'dshia-pinrow-body' },
            h(
              'div',
              { className: 'dshia-pinrow-meta' },
              h('span', null, 'x=' + numberText(pin.x) + '% · y=' + numberText(pin.y) + '%'),
              h(
                'button',
                {
                  type: 'button',
                  className: 'dshia-link',
                  title: t('dialog.remove'),
                  'aria-label': t('dialog.remove'),
                  onClick: () => removePin(pin.id),
                },
                '×',
              ),
            ),
            h('textarea', {
              className: 'dshia-textarea',
              rows: 2,
              value: pin.text,
              placeholder: t('dialog.placeholder'),
              ref: (node) => {
                if (node) textareaRefs.current.set(pin.id, node);
                else textareaRefs.current.delete(pin.id);
              },
              onChange: (event) => editPin(pin.id, event.target.value),
              onMouseDown: (event) => event.stopPropagation(),
            }),
          ),
        ),
      );

      return h(
        'div',
        {
          className: 'dshia-backdrop',
          role: 'presentation',
          onMouseDown: (event) => {
            if (event.target === event.currentTarget) onClose();
          },
        },
        h(
          'div',
          {
            className: 'dshia-dialog',
            role: 'dialog',
            'aria-modal': true,
            'aria-label': t('dialog.title'),
            tabIndex: -1,
            ref: dialogRef,
            onKeyDown,
          },
          h(
            'header',
            { className: 'dshia-header' },
            h(
              'div',
              { className: 'dshia-header-text' },
              h('h2', { className: 'dshia-title' }, t('dialog.title')),
              h('p', { className: 'dshia-subtitle' }, imageName(image, index) || t('dialog.title')),
            ),
            h(
              'div',
              { className: 'dshia-header-side' },
              images.length > 1
                ? h(
                    'span',
                    { className: 'dshia-counter' },
                    t('dialog.counter', { index: index + 1, total: images.length }),
                  )
                : null,
              h(
                'button',
                {
                  type: 'button',
                  className: 'dshia-iconbutton',
                  title: t('dialog.close'),
                  'aria-label': t('dialog.close'),
                  onClick: onClose,
                },
                '×',
              ),
            ),
          ),
          h(
            'div',
            { className: 'dshia-body' },
            h(
              'div',
              { className: 'dshia-stage' },
              h(
                'div',
                { className: 'dshia-stage-inner' },
                failed
                  ? h('button', { type: 'button', className: 'dshia-retry', onClick: retry }, t('gallery.retry'))
                  : url
                    ? h(
                        'div',
                        {
                          className: 'dshia-figure',
                          ref: figureRef,
                          onClick: addPin,
                          role: 'presentation',
                        },
                        h('img', { className: 'dshia-image', src: url, alt: name, ref: imgRef, draggable: false }),
                        pins.map((pin, pinIndex) =>
                          h(
                            'span',
                            {
                              key: pin.id,
                              className: 'dshia-pin',
                              style: { left: pin.x + '%', top: pin.y + '%' },
                              'aria-hidden': true,
                            },
                            String(pinIndex + 1),
                          ),
                        ),
                      )
                    : h('span', { className: 'dshia-tile-loading' }, t('gallery.loading')),
                images.length > 1
                  ? h(
                      React.Fragment,
                      null,
                      h(
                        'button',
                        {
                          type: 'button',
                          className: 'dshia-nav dshia-nav-prev',
                          disabled: index === 0,
                          'aria-label': t('dialog.counter', { index: Math.max(1, index), total: images.length }),
                          onClick: () => onNavigate(index - 1),
                        },
                        '‹',
                      ),
                      h(
                        'button',
                        {
                          type: 'button',
                          className: 'dshia-nav dshia-nav-next',
                          disabled: index >= images.length - 1,
                          'aria-label': t('dialog.counter', { index: Math.min(images.length, index + 2), total: images.length }),
                          onClick: () => onNavigate(index + 1),
                        },
                        '›',
                      ),
                    )
                  : null,
                url ? h('span', { className: 'dshia-tip' }, t('dialog.hint')) : null,
              ),
            ),
            h(
              'aside',
              { className: 'dshia-panel' },
              pins.length === 0
                ? h('p', { className: 'dshia-empty' }, t('dialog.empty'))
                : h('ol', { className: 'dshia-pinlist' }, pinRows),
              status ? h('p', { className: 'dshia-status', role: 'status' }, status) : null,
              h('p', { className: 'dshia-tip-text' }, t('dialog.tip')),
              h(
                'div',
                { className: 'dshia-actions' },
                h(
                  'button',
                  { type: 'button', className: 'dshia-button dshia-button-secondary', onClick: download, disabled: !url || busy },
                  t('dialog.download'),
                ),
                h(
                  'button',
                  { type: 'button', className: 'dshia-button dshia-button-secondary', onClick: clearPins, disabled: pins.length === 0 },
                  t('dialog.clear'),
                ),
                h(
                  'button',
                  {
                    type: 'button',
                    className: 'dshia-button dshia-button-primary',
                    onClick: insert,
                    disabled: !manifest(),
                  },
                  t('dialog.insert'),
                ),
              ),
            ),
          ),
        ),
      );
    }

    /* ----------------------------------------------------------------- styles */

    const CSS = `
.dshia-gallery { display: flex; flex-wrap: wrap; gap: 10px; max-width: 100%; }
.dshia-gallery[data-align="end"] { justify-content: flex-end; align-self: flex-end; }
.dshia-gallery[data-align="start"] { justify-content: flex-start; align-self: flex-start; }
.dshia-frame { position: relative; flex: none; display: grid; place-items: center; min-width: 44px; min-height: 44px; margin: 0; padding: 0; border: .5px solid var(--dsw-alias-border-l2-darkmode-thin); border-radius: var(--dsw-radius-xl, 20px); background: var(--dsw-alias-interactive-bg-hover); color: var(--dsw-alias-label-primary); cursor: zoom-in; overflow: hidden; }
.dshia-frame[data-variant="tile"] { width: 64px; min-width: 64px; height: 64px; min-height: 64px; }
.dshia-frame img { display: block; width: 100%; height: 100%; object-fit: cover; }
.dshia-frame:focus-visible, .dshia-frame-error:focus-visible { outline: var(--dsw-focus-ring-width, 2px) solid var(--dsw-focus-ring-color, var(--dsw-alias-state-business-primary)); outline-offset: 2px; }
.dshia-frame-error { max-width: 240px; padding: 10px 12px; border-radius: var(--dsw-radius-md, 12px); background: var(--dsw-alias-interactive-bg-hover-danger); color: var(--dsw-alias-label-tertiary); font-size: 12px; line-height: 18px; cursor: pointer; }
.dshia-frame-error[data-variant="tile"] { width: 64px; height: 64px; padding: 4px; border-radius: var(--dsw-radius-xl, 20px); overflow: hidden; }
.dshia-spinner { width: 16px; height: 16px; box-sizing: border-box; border-radius: 50%; border: 2px solid var(--dsw-alias-label-tertiary); border-top-color: transparent; animation: dshia-spin .9s linear infinite; }
@keyframes dshia-spin { to { transform: rotate(360deg); } }
@media (prefers-reduced-motion: reduce) { .dshia-spinner { animation: none; } }
.dshia-tile-loading { display: inline-flex; align-items: center; justify-content: center; min-width: 160px; min-height: 120px; padding: 10px 14px; box-sizing: border-box; border-radius: var(--dsw-radius-lg, 16px); background: var(--dsw-alias-interactive-bg-hover); color: var(--dsw-alias-label-tertiary); font-size: 12px; }
.dshia-frame-badge { position: absolute; top: 4px; right: 4px; min-width: 18px; height: 18px; padding: 0 4px; box-sizing: border-box; border-radius: 999px; background: var(--dsw-alias-brand-primary); color: var(--dsw-alias-label-primary-inverted, #fff); font: 600 11px/18px system-ui, -apple-system, "Segoe UI", sans-serif; text-align: center; }

.dshia-backdrop { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; padding: 20px; background: var(--dsw-alias-bg-mask-1, color-mix(in srgb, #000 48%, transparent)); backdrop-filter: var(--dsw-mask-blur, none); }
.dshia-dialog { width: min(1080px, 94vw); max-height: 92vh; display: flex; flex-direction: column; overflow: hidden; background: var(--dsw-specific-input-major, var(--dsw-alias-bg-layer-1)); color: var(--dsw-alias-label-primary); border: .5px solid var(--dsw-alias-border-l2-darkmode-thin); border-radius: var(--dsw-radius-xl, 20px); box-shadow: var(--dsw-elevation-prominent, 0 24px 60px color-mix(in srgb, #000 28%, transparent)); font: 14px/1.45 system-ui, -apple-system, "Segoe UI", sans-serif; outline: none; }
.dshia-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; padding: 14px 16px; border-bottom: 1px solid var(--dsw-alias-border-l2); }
.dshia-header-text { min-width: 0; }
.dshia-title { margin: 0; font-size: 15px; font-weight: 600; }
.dshia-subtitle { margin: 2px 0 0; font-size: 12px; color: var(--dsw-alias-label-secondary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 46vw; }
.dshia-header-side { display: flex; align-items: center; gap: 10px; flex: none; }
.dshia-counter { font-size: 12px; color: var(--dsw-alias-label-secondary); }
.dshia-iconbutton { border: 0; background: transparent; color: var(--dsw-alias-label-secondary); font-size: 20px; line-height: 1; width: 28px; height: 28px; border-radius: 8px; cursor: pointer; }
.dshia-iconbutton:hover { background: var(--dsw-alias-interactive-bg-hover, var(--dsw-alias-bg-layer-2)); color: var(--dsw-alias-label-primary); }
.dshia-body { display: flex; min-height: 0; flex: 1 1 auto; }
.dshia-stage { position: relative; flex: 1 1 auto; min-width: 0; min-height: 0; display: flex; align-items: center; justify-content: center; padding: 16px; background: var(--dsw-alias-bg-layer-2); overflow: auto; }
.dshia-stage-inner { position: relative; display: inline-flex; align-items: center; justify-content: center; }
.dshia-figure { position: relative; display: inline-block; cursor: crosshair; line-height: 0; border-radius: var(--dsw-radius-lg, 16px); overflow: hidden; }
.dshia-figure:focus-visible { outline: var(--dsw-focus-ring-width, 2px) solid var(--dsw-focus-ring-color, var(--dsw-alias-state-business-primary)); outline-offset: 3px; }
.dshia-image { display: block; max-width: min(62vw, 760px); max-height: 64vh; width: auto; height: auto; }
.dshia-pin { position: absolute; transform: translate(-50%, -50%); width: 22px; height: 22px; border-radius: 50%; background: var(--dsw-alias-brand-primary); color: var(--dsw-alias-label-primary-inverted, #fff); border: 2px solid var(--dsw-alias-bg-overlay, #fff); font: 600 11px/18px system-ui, -apple-system, "Segoe UI", sans-serif; text-align: center; pointer-events: none; box-shadow: 0 1px 4px color-mix(in srgb, #000 35%, transparent); }
.dshia-tip { position: absolute; left: 16px; top: 16px; padding: 4px 10px; border-radius: 999px; background: var(--dsw-alias-bg-overlay, var(--dsw-alias-bg-layer-1)); color: var(--dsw-alias-label-secondary); font-size: 12px; border: 1px solid var(--dsw-alias-border-l1); pointer-events: none; }
.dshia-nav { position: absolute; top: 50%; transform: translateY(-50%); width: 34px; height: 34px; border-radius: 50%; border: 1px solid var(--dsw-alias-border-l2); background: var(--dsw-alias-bg-overlay, var(--dsw-alias-bg-layer-1)); color: var(--dsw-alias-label-primary); font-size: 20px; line-height: 1; cursor: pointer; }
.dshia-nav:disabled { opacity: 0.35; cursor: default; }
.dshia-nav-prev { left: 8px; }
.dshia-nav-next { right: 8px; }
.dshia-retry { border: 1px solid var(--dsw-alias-state-error-primary); color: var(--dsw-alias-state-error-primary); background: transparent; border-radius: 10px; padding: 10px 14px; cursor: pointer; }
.dshia-panel { flex: 0 0 340px; min-width: 0; display: flex; flex-direction: column; gap: 10px; padding: 14px 16px; border-left: 1px solid var(--dsw-alias-border-l2); overflow-y: auto; max-height: 100%; }
.dshia-empty { margin: 0; color: var(--dsw-alias-label-secondary); font-size: 13px; }
.dshia-pinlist { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 10px; }
.dshia-pinrow { display: flex; gap: 10px; align-items: flex-start; }
.dshia-pinrow-number { flex: none; width: 22px; height: 22px; border-radius: 50%; background: var(--dsw-alias-brand-primary); color: var(--dsw-alias-label-primary-inverted, #fff); font: 600 11px/22px system-ui, -apple-system, "Segoe UI", sans-serif; text-align: center; }
.dshia-pinrow-body { flex: 1 1 auto; min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.dshia-pinrow-meta { display: flex; align-items: center; justify-content: space-between; gap: 8px; font-size: 11px; color: var(--dsw-alias-label-secondary); font-variant-numeric: tabular-nums; }
.dshia-link { border: 0; background: transparent; color: var(--dsw-alias-label-tertiary, var(--dsw-alias-label-secondary)); font-size: 16px; line-height: 1; width: 20px; height: 20px; border-radius: 6px; cursor: pointer; }
.dshia-link:hover { background: var(--dsw-alias-interactive-bg-hover, var(--dsw-alias-bg-layer-2)); color: var(--dsw-alias-label-primary); }
.dshia-textarea { width: 100%; box-sizing: border-box; resize: vertical; min-height: 52px; padding: 8px 10px; border-radius: 10px; border: 1px solid var(--dsw-alias-border-l2); background: var(--dsw-alias-bg-layer-2); color: var(--dsw-alias-label-primary); font: inherit; }
.dshia-textarea:focus { outline: 2px solid var(--dsw-alias-brand-primary); outline-offset: 0; }
.dshia-status { margin: 0; font-size: 12px; color: var(--dsw-alias-state-success-primary); }
.dshia-tip-text { margin: 0; font-size: 11px; line-height: 1.4; color: var(--dsw-alias-label-secondary); }
.dshia-actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: auto; padding-top: 4px; }
.dshia-button { border-radius: 10px; padding: 8px 12px; font: inherit; cursor: pointer; border: 1px solid var(--dsw-alias-border-l2); background: var(--dsw-alias-bg-layer-2); color: var(--dsw-alias-label-primary); }
.dshia-button:disabled { opacity: 0.5; cursor: default; }
.dshia-button-primary { border-color: transparent; background: var(--dsw-alias-brand-primary); color: var(--dsw-alias-label-primary-inverted, #fff); }
.dshia-button-secondary:hover:not(:disabled) { background: var(--dsw-alias-interactive-bg-hover, var(--dsw-alias-bg-layer-1)); }
@media (max-width: 820px) {
  .dshia-body { flex-direction: column; }
  .dshia-panel { flex: 0 0 auto; border-left: 0; border-top: 1px solid var(--dsw-alias-border-l2); max-height: 40vh; }
  .dshia-image { max-width: 86vw; max-height: 44vh; }
  .dshia-subtitle { max-width: 60vw; }
}
`;

    function mountStyles(text) {
      if (typeof document === 'undefined') return () => undefined;
      const style = document.createElement('style');
      style.setAttribute('data-plugin', PLUGIN);
      style.setAttribute('data-plugin-css', PLUGIN + '/styles.css');
      style.textContent = text;
      document.head.appendChild(style);
      return () => {
        style.remove();
      };
    }

    /* ------------------------------------------------------------------ entry */

    return {
      name: PLUGIN,
      inject: ['slots', 'locale'],
      apply(ctx) {
        const service = (key) => {
          try {
            if (ctx && ctx[key]) return ctx[key];
            if (ctx && typeof ctx.get === 'function') return ctx.get(key);
          } catch (error) {
            return undefined;
          }
          return undefined;
        };
        const effect = (factory, label) => {
          if (ctx && typeof ctx.effect === 'function') return ctx.effect(factory, label);
          return factory();
        };
        const slots = service('slots');
        const locale = service('locale');
        if (!slots) {
          console.error(PLUGIN + ': the slots service is missing, so the image comments cannot render');
          return;
        }
        try {
          if (locale && typeof locale.register === 'function') {
            effect(() => locale.register(NS, { en, ru }), PLUGIN + ': dictionaries');
          }
        } catch (error) {
          console.error(PLUGIN + ': the dictionaries could not be registered', error);
        }
        try {
          effect(() => mountStyles(CSS), PLUGIN + ': styles');
        } catch (error) {
          console.error(PLUGIN + ': the styles could not be mounted', error);
        }

        const userImages = function UserImages(props) {
          return h(AnnotatableImages, { role: 'user', props });
        };
        const assistantImages = function AssistantImages(props) {
          return h(AnnotatableImages, { role: 'assistant', props });
        };

        const contributions = [
          ['conversation.chat.user.images', 'user', userImages],
          ['conversation.chat.message.images', 'assistant', assistantImages],
        ];
        contributions.forEach(([name, id, component]) => {
          try {
            slots.inject(name, () =>
              slots.register({ name, id: 'image-annotate-' + id, priority: 50, locale: NS }, component),
            );
          } catch (error) {
            console.error(PLUGIN + ': the ' + name + ' image entry could not be registered', error);
          }
        });
        try {
          if (typeof window !== 'undefined') {
            window.__dshImageAnnotate = { name: PLUGIN, version: '0.1.0', slots: contributions.map(([name]) => name) };
          }
          console.info(PLUGIN + ': image comments are active on ' + contributions.length + ' image slots');
        } catch (error) {
          /* diagnostics only */
        }
      },
    };
  },
});
