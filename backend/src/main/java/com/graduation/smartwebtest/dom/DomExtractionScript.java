package com.graduation.smartwebtest.dom;

public final class DomExtractionScript {
    private DomExtractionScript() {}

    public static final String SCRIPT = """
        (() => {
          const maxElements = 200;
          const cut = (value, length) => {
            const text = String(value ?? '').replace(/\\s+/g, ' ').trim();
            return text ? text.slice(0, length) : null;
          };
          const attr = (el, name) => cut(el.getAttribute(name), 160);
          const intAttr = (el, name) => {
            const value = el.getAttribute(name);
            return value && /^\\d{1,6}$/.test(value) ? Number(value) : null;
          };
          const visible = (el) => {
            const style = getComputedStyle(el);
            return style.display !== 'none' && style.visibility !== 'hidden' &&
              el.getClientRects().length > 0;
          };
          const labelText = (el) => {
            if (el.labels?.length) return cut(Array.from(el.labels).map(x => x.innerText).join(' '), 160);
            const labelledBy = el.getAttribute('aria-labelledby');
            if (labelledBy) {
              return cut(labelledBy.split(/\\s+/).map(id => document.getElementById(id)?.innerText).join(' '), 160);
            }
            const label = el.closest('label');
            return label ? cut(label.innerText, 160) : null;
          };
          const implicitRole = (el) => {
            const tag = el.tagName.toLowerCase();
            if (tag === 'button') return 'button';
            if (tag === 'a') return 'link';
            if (tag === 'select') return 'combobox';
            if (tag === 'textarea') return 'textbox';
            if (tag === 'form') return 'form';
            if (tag === 'input') {
              const type = (el.getAttribute('type') || 'text').toLowerCase();
              if (type === 'checkbox') return 'checkbox';
              if (type === 'radio') return 'radio';
              if (['button', 'submit', 'reset'].includes(type)) return 'button';
              return 'textbox';
            }
            return null;
          };
          const cssPath = (el) => {
            const parts = [];
            let current = el;
            for (let depth = 0; current && depth < 8; depth++, current = current.parentElement) {
              if (current.id) {
                parts.unshift('#' + CSS.escape(current.id));
                break;
              }
              const tag = current.tagName.toLowerCase();
              if (!current.parentElement) {
                parts.unshift(tag);
                break;
              }
              const siblings = Array.from(current.parentElement?.children || []).filter(x => x.tagName === current.tagName);
              parts.unshift(tag + ':nth-of-type(' + (siblings.indexOf(current) + 1) + ')');
            }
            return parts.join(' > ');
          };
          const selectors = 'button,input,select,textarea,a[href],form,[role="button"],[role="checkbox"],[role="link"],[role="textbox"],[role="combobox"]';
          const nodes = Array.from(document.querySelectorAll(selectors)).filter(visible);
          const elements = nodes.slice(0, maxElements).map((el, index) => {
            const tagName = el.tagName.toLowerCase();
            const type = attr(el, 'type');
            const role = attr(el, 'role') || implicitRole(el);
            const id = attr(el, 'id');
            const name = attr(el, 'name');
            const placeholder = attr(el, 'placeholder');
            const ariaLabel = attr(el, 'aria-label');
            const label = labelText(el);
            const text = cut(el.innerText, 160);
            const candidates = [];
            const testId = attr(el, 'data-testid');
            if (testId) candidates.push({strategy: 'testId', value: testId});
            const accessibleName = ariaLabel || label || (['button', 'a'].includes(tagName) ? text : null);
            if (role && accessibleName) candidates.push({strategy: 'role', value: role, name: accessibleName});
            if (label) candidates.push({strategy: 'label', value: label});
            if (placeholder) candidates.push({strategy: 'placeholder', value: placeholder});
            if (id) candidates.push({strategy: 'id', value: id});
            if (name) candidates.push({strategy: 'name', value: name});
            candidates.push({strategy: 'css', value: cssPath(el)});
            let href = null;
            if (tagName === 'a') {
              try {
                const target = new URL(el.getAttribute('href'), location.href);
                if (target.origin === location.origin) href = cut(target.pathname, 512);
              } catch (_) {}
            }
            const options = tagName === 'select'
              ? Array.from(el.options).slice(0, 30).map(option => ({
                  value: cut(option.value, 80), label: cut(option.textContent, 80)
                })) : [];
            return {
              elementId: 'E' + String(index + 1).padStart(3, '0'),
              tagName, type, role, id, name, placeholder, ariaLabel, label,
              text, href, options, locatorCandidates: candidates,
              maxLength: intAttr(el, 'maxlength'),
              minLength: intAttr(el, 'minlength'),
              required: el.hasAttribute('required') ? true : null,
              pattern: attr(el, 'pattern')
            };
          });
          return {elements, totalElements: nodes.length, truncated: nodes.length > maxElements};
        })()
        """;
}
