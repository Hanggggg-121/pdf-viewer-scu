/**
 * 公共前端工具：请求封装、令牌携带、提示、格式化。
 * 失败时统一抛出 {code, message}，页面按 message 提示。
 */
(function (window) {
    'use strict';

    const STORAGE_TOKEN = 'pm_token';
    const STORAGE_USER = 'pm_user';
    const STORAGE_PERM = 'pm_permissions';

    const PM = {
        token: localStorage.getItem(STORAGE_TOKEN) || '',
        user: safeParse(localStorage.getItem(STORAGE_USER)),
        permissions: safeParse(localStorage.getItem(STORAGE_PERM)) ||
            { canDownload: false, canPrint: false, canEdit: false },

        setSession(token, user, permissions) {
            this.token = token || '';
            this.user = user || null;
            this.permissions = permissions || { canDownload: false, canPrint: false, canEdit: false };
            if (token) {
                localStorage.setItem(STORAGE_TOKEN, token);
            } else {
                localStorage.removeItem(STORAGE_TOKEN);
            }
            if (user) {
                localStorage.setItem(STORAGE_USER, JSON.stringify(user));
            } else {
                localStorage.removeItem(STORAGE_USER);
            }
            if (permissions) {
                localStorage.setItem(STORAGE_PERM, JSON.stringify(permissions));
            } else {
                localStorage.removeItem(STORAGE_PERM);
            }
        },

        async refresh() {
            const data = await this.request('/api/auth/me');
            this.setSession(this.token, data.user, data.permissions);
            return data;
        },

        clearSession() {
            this.setSession('', null, null);
        },

        isAdmin() {
            return this.user && this.user.role === 'Admin';
        },

        isDocAdmin() {
            return this.user && (this.user.role === 'Admin' || this.user.role === 'DocAdmin');
        },

        /**
         * @param {string} path
         * @param {object} options {method, body, headers, raw}
         */
        async request(path, options) {
            const opts = options || {};
            const headers = Object.assign({}, opts.headers || {});
            if (PM.token) {
                headers['Authorization'] = 'Bearer ' + PM.token;
            }
            let body = opts.body;
            if (body && !(body instanceof FormData) && typeof body === 'object') {
                headers['Content-Type'] = 'application/json';
                body = JSON.stringify(body);
            }
            const resp = await fetch(path, {
                method: opts.method || 'GET',
                headers: headers,
                body: body
            });
            if (resp.status === 401) {
                PM.clearSession();
                const atIndex = /index\.html$/.test(location.pathname) ||
                    location.pathname === '/' || location.pathname === '';
                if (!atIndex) {
                    location.href = 'index.html';
                }
                throw { code: 401, message: '登录已过期，请重新登录' };
            }
            if (opts.raw) {
                if (!resp.ok) {
                    throw { code: resp.status, message: '请求失败（' + resp.status + '）' };
                }
                return resp;
            }
            let json;
            try {
                json = await resp.json();
            } catch (e) {
                throw { code: resp.status, message: '服务器返回异常' };
            }
            if (json.code === 0) {
                return json.data;
            }
            throw { code: json.code, message: json.message || '操作失败' };
        },

        toast(message, type) {
            const el = document.createElement('div');
            el.className = 'toast ' + (type || 'info');
            el.textContent = message;
            document.body.appendChild(el);
            setTimeout(() => {
                el.style.transition = 'opacity .3s';
                el.style.opacity = '0';
                setTimeout(() => el.remove(), 320);
            }, type === 'err' ? 3600 : 2200);
        },

        esc(value) {
            if (value === null || value === undefined) {
                return '';
            }
            return String(value)
                .replace(/&/g, '&amp;')
                .replace(/</g, '&lt;')
                .replace(/>/g, '&gt;')
                .replace(/"/g, '&quot;')
                .replace(/'/g, '&#39;');
        },

        fmtSize(bytes) {
            if (!bytes && bytes !== 0) {
                return '-';
            }
            if (bytes < 1024) {
                return bytes + ' B';
            }
            if (bytes < 1024 * 1024) {
                return (bytes / 1024).toFixed(1) + ' KB';
            }
            return (bytes / 1024 / 1024).toFixed(2) + ' MB';
        },

        fmtDate(value) {
            if (!value) {
                return '-';
            }
            return String(value).replace('T', ' ').substring(0, 19);
        },

        statusText(status) {
            return ({ 1: '可用', 2: '锁定', 3: '归档', 5: '异常' })[status] || '未知';
        },

        statusClass(status) {
            return ({ 1: 's1', 2: 's2', 3: 's3', 5: 's5' })[status] || 's3';
        },

        roleText(role) {
            return ({ Admin: '系统管理员', DocAdmin: '文档管理员', GeneralUser: '普通用户' })[role] || role;
        },

        requireLogin() {
            if (!PM.token || !PM.user) {
                location.href = 'index.html';
            }
        },

        openModal(options) {
            const mask = document.createElement('div');
            mask.className = 'modal-mask';
            mask.innerHTML =
                '<div class="modal' + (options.wide ? ' wide' : '') + '">' +
                '<div class="modal-head"><h3>' + PM.esc(options.title) + '</h3>' +
                '<span class="pm-window-hint">拖动标题栏移动 · 拖边缘缩放</span>' +
                '<button class="close" type="button" aria-label="关闭">×</button></div>' +
                '<div class="modal-body' + (options.bodyClass ? ' ' + options.bodyClass : '') + '">' +
                (options.body || '') + '</div>' +
                (options.footer === false ? '' :
                    '<div class="modal-foot">' +
                    '<button class="btn btn-ghost" type="button" data-close>取消</button>' +
                    '<button class="btn btn-primary" type="button" data-ok>' + PM.esc(options.okText || '确定') + '</button>' +
                    '</div>') +
                '</div>';
            document.body.appendChild(mask);

            const box = mask.querySelector('.modal');
            box.dataset.key = options.key || options.title || 'default';
            if (options.width) {
                box.style.width = options.width;
            }
            if (options.height) {
                box.style.height = options.height;
            }
            enableFloatingModal(box);

            const close = () => {
                if (typeof options.onClose === 'function') {
                    try {
                        options.onClose(mask);
                    } catch (e) {
                        // 关闭回调不应阻止弹窗关闭
                    }
                }
                mask.remove();
            };
            mask.querySelector('.close').onclick = close;
            const cancel = mask.querySelector('[data-close]');
            if (cancel) {
                cancel.onclick = close;
            }
            const ok = mask.querySelector('[data-ok]');
            if (ok && options.onOk) {
                ok.onclick = async () => {
                    try {
                        ok.disabled = true;
                        await options.onOk(mask);
                        close();
                    } catch (e) {
                        PM.toast(e.message || '操作失败', 'err');
                    } finally {
                        ok.disabled = false;
                    }
                };
            }
            if (options.onOpen) {
                options.onOpen(mask);
            }
            return { el: mask, close: close };
        },

        confirm(message) {
            return new Promise((resolve) => {
                const modal = PM.openModal({
                    title: '操作确认',
                    body: '<div style="line-height:1.8">' + PM.esc(message) + '</div>',
                    okText: '确认',
                    onOk: () => resolve(true)
                });
                const cancel = modal.el.querySelector('[data-close]');
                cancel.addEventListener('click', () => resolve(false), { once: true });
                const close = modal.el.querySelector('.close');
                close.addEventListener('click', () => resolve(false), { once: true });
            });
        }
    };

    function safeParse(text) {
        if (!text) {
            return null;
        }
        try {
            return JSON.parse(text);
        } catch (e) {
            return null;
        }
    }

    /**
     * 让当前弹窗固定在屏幕上：标题栏拖动移动，四边和四角拖动缩放。
     * 位置和大小按弹窗标题保存在 sessionStorage，关闭后再次打开可恢复。
     */
    function enableFloatingModal(box) {
        if (!box || box.dataset.floating === '1') {
            return;
        }
        box.dataset.floating = '1';

        const margin = 8;
        const minWidth = 360;
        const minHeight = 180;
        const key = box.dataset.key || 'default';
        const rect = box.getBoundingClientRect();
        const viewportW = Math.max(360, window.innerWidth);
        const viewportH = Math.max(240, window.innerHeight);
        const clamp = (value, min, max) => Math.max(min, Math.min(value, max));

        let width = Math.min(Math.max(rect.width || 520, minWidth), viewportW - margin * 2);
        let height = Math.min(Math.max(rect.height || 300, minHeight), viewportH - margin * 2);
        let left = Math.min(Math.max(rect.left || margin, margin), viewportW - width - margin);
        let top = Math.min(Math.max(rect.top || margin, margin), viewportH - height - margin);

        try {
            const saved = JSON.parse(sessionStorage.getItem('pm-modal-rect:' + key) || 'null');
            if (saved && Number.isFinite(saved.left) && Number.isFinite(saved.top) &&
                Number.isFinite(saved.width) && Number.isFinite(saved.height)) {
                width = clamp(saved.width, minWidth, viewportW - margin * 2);
                height = clamp(saved.height, minHeight, viewportH - margin * 2);
                left = clamp(saved.left, margin, viewportW - width - margin);
                top = clamp(saved.top, margin, viewportH - height - margin);
            }
        } catch (ignored) {
            // sessionStorage 不可用时使用默认位置
        }

        box.classList.add('pm-floating');
        box.style.width = Math.round(width) + 'px';
        box.style.height = Math.round(height) + 'px';
        box.style.left = Math.round(left) + 'px';
        box.style.top = Math.round(top) + 'px';

        const saveRect = () => {
            try {
                sessionStorage.setItem('pm-modal-rect:' + key, JSON.stringify({
                    left: parseFloat(box.style.left) || margin,
                    top: parseFloat(box.style.top) || margin,
                    width: box.offsetWidth,
                    height: box.offsetHeight
                }));
            } catch (ignored) {
                // 忽略隐私模式下的存储限制
            }
        };

        const head = box.querySelector('.modal-head');
        let drag = null;
        let resize = null;

        head.addEventListener('pointerdown', (e) => {
            if (e.button !== 0 || e.target.closest('button,a,input,select,textarea')) {
                return;
            }
            drag = {
                x: e.clientX,
                y: e.clientY,
                left: parseFloat(box.style.left) || margin,
                top: parseFloat(box.style.top) || margin
            };
            try {
                head.setPointerCapture(e.pointerId);
            } catch (ignored) {
                // 某些浏览器不支持指针捕获时仍可继续拖动
            }
            box.classList.add('pm-dragging');
            e.preventDefault();
        });

        head.addEventListener('pointermove', (e) => {
            if (!drag) {
                return;
            }
            const maxLeft = Math.max(margin, viewportW - box.offsetWidth - margin);
            const maxTop = Math.max(margin, viewportH - box.offsetHeight - margin);
            box.style.left = Math.round(clamp(drag.left + e.clientX - drag.x, margin, maxLeft)) + 'px';
            box.style.top = Math.round(clamp(drag.top + e.clientY - drag.y, margin, maxTop)) + 'px';
        });

        const stopDrag = (e) => {
            if (!drag) {
                return;
            }
            drag = null;
            box.classList.remove('pm-dragging');
            try {
                head.releasePointerCapture(e.pointerId);
            } catch (ignored) {
                // 指针已释放时忽略
            }
            saveRect();
        };
        head.addEventListener('pointerup', stopDrag);
        head.addEventListener('pointercancel', stopDrag);

        const dirs = ['n', 's', 'e', 'w', 'ne', 'nw', 'se', 'sw'];
        dirs.forEach((dir) => {
            const handle = document.createElement('div');
            handle.className = 'pm-resize-handle ' + dir;
            handle.dataset.dir = dir;
            handle.title = dir === 'se' ? '拖动这里调整窗口大小' : '拖动边缘调整窗口大小';
            handle.setAttribute('aria-label', '拖动调整窗口大小');
            box.appendChild(handle);

            handle.addEventListener('pointerdown', (e) => {
                if (e.button !== 0) {
                    return;
                }
                resize = {
                    x: e.clientX,
                    y: e.clientY,
                    left: parseFloat(box.style.left) || margin,
                    top: parseFloat(box.style.top) || margin,
                    width: box.offsetWidth,
                    height: box.offsetHeight,
                    dir: dir,
                    handle: handle
                };
                try {
                    handle.setPointerCapture(e.pointerId);
                } catch (ignored) {
                    // 某些浏览器不支持指针捕获时仍可继续缩放
                }
                box.classList.add('pm-resizing');
                e.preventDefault();
                e.stopPropagation();
            });

            handle.addEventListener('pointermove', (e) => {
                if (!resize || resize.handle !== handle) {
                    return;
                }
                const dx = e.clientX - resize.x;
                const dy = e.clientY - resize.y;
                let nextLeft = resize.left;
                let nextTop = resize.top;
                let nextWidth = resize.width;
                let nextHeight = resize.height;

                if (dir.indexOf('e') >= 0) {
                    nextWidth = resize.width + dx;
                }
                if (dir.indexOf('s') >= 0) {
                    nextHeight = resize.height + dy;
                }
                if (dir.indexOf('w') >= 0) {
                    nextWidth = resize.width - dx;
                    nextLeft = resize.left + dx;
                }
                if (dir.indexOf('n') >= 0) {
                    nextHeight = resize.height - dy;
                    nextTop = resize.top + dy;
                }

                if (nextWidth < minWidth) {
                    if (dir.indexOf('w') >= 0) {
                        nextLeft = resize.left + resize.width - minWidth;
                    }
                    nextWidth = minWidth;
                }
                if (nextHeight < minHeight) {
                    if (dir.indexOf('n') >= 0) {
                        nextTop = resize.top + resize.height - minHeight;
                    }
                    nextHeight = minHeight;
                }

                if (nextLeft < margin) {
                    nextWidth -= (margin - nextLeft);
                    nextLeft = margin;
                }
                if (nextTop < margin) {
                    nextHeight -= (margin - nextTop);
                    nextTop = margin;
                }
                const maxRight = viewportW - margin;
                const maxBottom = viewportH - margin;
                if (nextLeft + nextWidth > maxRight) {
                    nextWidth = maxRight - nextLeft;
                }
                if (nextTop + nextHeight > maxBottom) {
                    nextHeight = maxBottom - nextTop;
                }

                nextWidth = Math.max(minWidth, nextWidth);
                nextHeight = Math.max(minHeight, nextHeight);
                box.style.left = Math.round(nextLeft) + 'px';
                box.style.top = Math.round(nextTop) + 'px';
                box.style.width = Math.round(nextWidth) + 'px';
                box.style.height = Math.round(nextHeight) + 'px';
            });

            const stopResize = (e) => {
                if (!resize || resize.handle !== handle) {
                    return;
                }
                resize = null;
                box.classList.remove('pm-resizing');
                try {
                    handle.releasePointerCapture(e.pointerId);
                } catch (ignored) {
                    // 指针已释放时忽略
                }
                saveRect();
            };
            handle.addEventListener('pointerup', stopResize);
            handle.addEventListener('pointercancel', stopResize);
        });
    }

    window.PM = PM;
})(window);
