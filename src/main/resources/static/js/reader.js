import * as pdfjsLib from '../lib/pdfjs/build/pdf.min.js';

PM.requireLogin();

const $ = (id) => document.getElementById(id);
const query = new URLSearchParams(location.search);
const docId = Number(query.get('docId') || 0);
const autoPrint = query.get('print') === '1';
const autoPrintPages = query.get('pages') || '';
const autoPrintCopies = Number(query.get('copies') || 1);

pdfjsLib.GlobalWorkerOptions.workerSrc = new URL('../lib/pdfjs/build/pdf.worker.min.js', import.meta.url).href;

const state = {
    pdfDoc: null,
    pageNo: 1,
    scale: 1.25,
    rotation: 0,
    fitWidth: true,
    annoMode: false,
    annotations: [],
    bookmarks: [],
    renderTask: null,
    ocrPolling: 0,
    thumbSize: 132,
    meta: null
};

const canvas = $('pdfCanvas');
const ctx = canvas.getContext('2d');
const pageShell = $('pageShell');
const annoLayer = $('annoLayer');
const stage = $('stage');

// “返回”固定回到文档列表首页，不能依赖 history.back()：
// 若阅读器在新标签页/直接输入地址打开，浏览器没有上一条历史记录，history.back() 会毫无反应。
const backBtn = $('backBtn');
if (backBtn) {
    backBtn.onclick = () => {
        location.href = 'home.html?return=1';
    };
}

init();

async function init() {
    if (!docId) {
        PM.toast('缺少文档编号，无法打开阅读器', 'err');
        return;
    }
    $('statusTip').textContent = '正在加载文档…';
    try {
        try {
            await PM.refresh();
        } catch (e) {
            // 沿用本地缓存权限，不阻断阅读
        }
        state.meta = await PM.request('/api/documents/' + docId + '/pages');
        $('docTitle').textContent = state.meta.fileName || ('文档 ' + docId);
        $('totalPage').textContent = state.meta.pageCount || '-';

        const resp = await PM.request('/api/documents/' + docId + '/file', { raw: true });
        const contentType = resp.headers.get('Content-Type') || '';
        if (contentType.indexOf('application/json') >= 0) {
            const json = await resp.json();
            throw { message: json.message || '文档加载失败' };
        }
        const buffer = await resp.arrayBuffer();

        state.pdfDoc = await pdfjsLib.getDocument({
            data: new Uint8Array(buffer),
            cMapUrl: new URL('../lib/pdfjs/cmaps/', import.meta.url).href,
            cMapPacked: true,
            standardFontDataUrl: new URL('../lib/pdfjs/standard_fonts/', import.meta.url).href
        }).promise;
        $('totalPage').textContent = state.pdfDoc.numPages;
        $('statusTip').textContent = '';

        bindEvents();
        applyPermissionUi();
        const savedPage = readProgress();
        await renderPage(savedPage);
        buildThumbnails();
        buildOutline();
        await loadBookmarks();
        await loadAnnotations();
        PM.request('/api/documents/' + docId + '/read', { method: 'POST' }).catch(() => {});
        if (autoPrint) {
            setTimeout(() => doPrint(autoPrintPages, autoPrintCopies, true), 900);
        }
    } catch (e) {
        $('statusTip').textContent = '加载失败：' + (e.message || '未知错误');
        if ($('retryBtn')) {
            $('retryBtn').style.display = '';
        }
        PM.toast(e.message || '文档加载失败，请重试', 'err');
    }
}

function progressKey() {
    return 'pm_read_progress_' + docId;
}

function readProgress() {
    try {
        const saved = JSON.parse(localStorage.getItem(progressKey()) || 'null');
        const total = state.pdfDoc ? state.pdfDoc.numPages : 0;
        if (saved && saved.page >= 1 && (!total || saved.page <= total)) {
            return saved.page;
        }
    } catch (e) {
        // 忽略损坏的进度
    }
    return 1;
}

function saveProgress(page) {
    try {
        localStorage.setItem(progressKey(), JSON.stringify({
            page: page, time: Date.now(), title: state.meta ? state.meta.fileName : ''
        }));
    } catch (e) {
        // 忽略浏览器存储异常
    }
}

function bindEvents() {
    $('prevBtn').onclick = () => goTo(state.pageNo - 1);
    $('nextBtn').onclick = () => goTo(state.pageNo + 1);
    $('jumpBtn').onclick = () => {
        const target = Number($('jumpInput').value);
        if (target) {
            goTo(target);
        }
    };
    $('jumpInput').addEventListener('keydown', (event) => {
        if (event.key === 'Enter') {
            const target = Number($('jumpInput').value);
            if (target) {
                goTo(target);
            }
        }
    });
    $('zoomInBtn').onclick = () => {
        state.fitWidth = false;
        state.scale = Math.min(4, state.scale + 0.2);
        renderPage(state.pageNo);
        hintScale();
    };
    $('zoomOutBtn').onclick = () => {
        state.fitWidth = false;
        state.scale = Math.max(0.4, state.scale - 0.2);
        renderPage(state.pageNo);
        hintScale();
    };
    $('rotateBtn').onclick = () => {
        state.rotation = (state.rotation + 90) % 360;
        renderPage(state.pageNo);
        $('statusTip').textContent = '已旋转至 ' + state.rotation + '°';
    };
    $('fitBtn').onclick = () => {
        state.fitWidth = true;
        state.scale = 1.25;
        renderPage(state.pageNo);
        $('statusTip').textContent = '已适应窗口宽度';
    };
    $('fullBtn').onclick = () => {
        if (!document.fullscreenElement) {
            document.documentElement.requestFullscreen().catch(() => PM.toast('当前浏览器不支持全屏', 'err'));
        } else {
            document.exitFullscreen();
        }
    };
    $('printBtn').onclick = openPrintModal;
    $('downloadBtn').onclick = doDownload;
    $('ocrBtn').onclick = doOcr;
    $('bookmarkBtn').onclick = addBookmark;
    $('annoBtn').onclick = toggleAnnoMode;
    annoLayer.onclick = onPageClick;
    if ($('retryBtn')) {
        $('retryBtn').onclick = () => location.reload();
    }
    if ($('thumbSizeBtn')) {
        $('thumbSizeBtn').onclick = () => {
            state.thumbSize = state.thumbSize === 132 ? 180 : 132;
            buildThumbnails();
            $('statusTip').textContent = '缩略图大小：' + (state.thumbSize === 132 ? '标准' : '大图');
        };
    }

    // 滚轮翻页：触控板/鼠标滚动超过阈值后翻一页，避免连续触发。
    let wheelLock = false;
    stage.addEventListener('wheel', (event) => {
        if (event.ctrlKey || event.shiftKey) {
            return;
        }
        if (Math.abs(event.deltaY) < 24) {
            return;
        }
        event.preventDefault();
        if (wheelLock) {
            return;
        }
        wheelLock = true;
        goTo(state.pageNo + (event.deltaY > 0 ? 1 : -1));
        setTimeout(() => { wheelLock = false; }, 260);
    }, { passive: false });

    // 双击画布快速放大/还原。
    canvas.addEventListener('dblclick', () => {
        state.fitWidth = false;
        if (state.scale >= 2.2) {
            state.scale = 1.25;
        } else {
            state.scale = Math.min(4, state.scale + 0.5);
        }
        renderPage(state.pageNo);
        hintScale();
    });

    document.querySelectorAll('.side-tabs button').forEach((btn) => {
        btn.onclick = () => {
            document.querySelectorAll('.side-tabs button').forEach((b) => b.classList.remove('active'));
            btn.classList.add('active');
            ['thumbs', 'outline', 'bookmarks', 'annos'].forEach((key) => {
                $('panel-' + key).classList.toggle('hidden', key !== btn.dataset.panel);
            });
        };
    });

    document.addEventListener('keydown', (event) => {
        if (event.target.tagName === 'INPUT' || event.target.tagName === 'TEXTAREA') {
            return;
        }
        if (event.key === 'ArrowLeft' || event.key === 'PageUp') {
            goTo(state.pageNo - 1);
        } else if (event.key === 'ArrowRight' || event.key === 'PageDown') {
            goTo(state.pageNo + 1);
        }
    });

    let resizeTimer = null;
    window.addEventListener('resize', () => {
        clearTimeout(resizeTimer);
        resizeTimer = setTimeout(() => renderPage(state.pageNo, true), 220);
    });
}

function hintScale() {
    $('statusTip').textContent = '显示比例 ' + Math.round(state.scale * 100) + '%';
}

function applyPermissionUi() {
    if (!PM.permissions.canPrint) {
        $('printBtn').disabled = true;
        $('printBtn').title = '当前角色无打印权限';
    }
    if (!PM.permissions.canDownload) {
        $('downloadBtn').disabled = true;
        $('downloadBtn').title = '当前角色无下载权限';
    }
    if (!PM.permissions.canEdit) {
        $('ocrBtn').disabled = true;
        $('ocrBtn').title = '当前角色无编辑权限';
    }
}

function clamp(page) {
    if (!state.pdfDoc) {
        return 1;
    }
    return Math.max(1, Math.min(state.pdfDoc.numPages, page));
}

function goTo(page) {
    const target = clamp(page);
    if (target === state.pageNo && !state.fitWidth) {
        return;
    }
    renderPage(target);
}

async function renderPage(pageNo, keepScroll) {
    if (!state.pdfDoc) {
        return;
    }
    const target = clamp(pageNo);
    const oldScroll = stage.scrollTop;
    try {
        const page = await state.pdfDoc.getPage(target);
        let scale = state.scale;
        if (state.fitWidth) {
            const baseViewport = page.getViewport({ scale: 1, rotation: state.rotation });
            const available = Math.max(320, stage.clientWidth - 56);
            scale = available / baseViewport.width;
        }
        const viewport = page.getViewport({ scale: scale, rotation: state.rotation });
        const dpr = window.devicePixelRatio || 1;
        canvas.width = Math.floor(viewport.width * dpr);
        canvas.height = Math.floor(viewport.height * dpr);
        canvas.style.width = Math.floor(viewport.width) + 'px';
        canvas.style.height = Math.floor(viewport.height) + 'px';

        if (state.renderTask) {
            try {
                state.renderTask.cancel();
            } catch (e) {
                // 忽略取消异常
            }
        }
        const renderParams = { canvasContext: ctx, viewport: viewport };
        if (dpr !== 1) {
            renderParams.transform = [dpr, 0, 0, dpr, 0, 0];
        }
        state.renderTask = page.render(renderParams);
        await state.renderTask.promise;
        state.renderTask = null;

        state.pageNo = target;
        saveProgress(target);
        $('currentPage').textContent = target;
        $('jumpInput').max = state.pdfDoc.numPages;
        renderAnnotations();
        highlightThumb();
        if (keepScroll) {
            stage.scrollTop = oldScroll;
        }
    } catch (e) {
        if (e && e.name === 'RenderingCancelledException') {
            return;
        }
        PM.toast('页面渲染失败：' + (e.message || '未知错误'), 'err');
    }
}

// ---------------------------------------------------------------- 缩略图 / 目录

async function buildThumbnails() {
    const panel = $('panel-thumbs');
    panel.innerHTML = '';
    const total = state.pdfDoc.numPages;
    const limit = Math.min(total, 60);
    for (let i = 1; i <= limit; i++) {
        try {
            const page = await state.pdfDoc.getPage(i);
            const base = page.getViewport({ scale: 1 });
            const scale = state.thumbSize / base.width;
            const viewport = page.getViewport({ scale: scale });
            const thumbCanvas = document.createElement('canvas');
            thumbCanvas.width = Math.floor(viewport.width);
            thumbCanvas.height = Math.floor(viewport.height);
            await page.render({ canvasContext: thumbCanvas.getContext('2d'), viewport: viewport }).promise;
            const item = document.createElement('div');
            item.className = 'thumb-item';
            item.dataset.page = i;
            item.appendChild(thumbCanvas);
            const label = document.createElement('span');
            label.textContent = '第 ' + i + ' 页';
            item.appendChild(label);
            item.onclick = () => goTo(i);
            panel.appendChild(item);
        } catch (e) {
            break;
        }
    }
    if (total > limit) {
        const tip = document.createElement('div');
        tip.style.cssText = 'font-size:12px;color:#6b7280;padding:8px 4px;line-height:1.6';
        tip.textContent = '文档共 ' + total + ' 页，缩略图仅生成前 ' + limit + ' 页以保证加载速度，可用跳页定位其余页面。';
        panel.appendChild(tip);
    }
    highlightThumb();
}

function highlightThumb() {
    document.querySelectorAll('.thumb-item').forEach((item) => {
        item.classList.toggle('active', Number(item.dataset.page) === state.pageNo);
    });
}

async function buildOutline() {
    const panel = $('panel-outline');
    panel.innerHTML = '';
    let outline = null;
    try {
        outline = await state.pdfDoc.getOutline();
    } catch (e) {
        outline = null;
    }
    if (!outline || !outline.length) {
        panel.innerHTML = '<div style="color:#6b7280;font-size:12px;line-height:1.7">该文档没有内置目录（PDF 大纲）。可以使用左侧缩略图或跳页定位。</div>';
        return;
    }
    const search = document.createElement('input');
    search.placeholder = '搜索目录标题…';
    search.style.cssText = 'width:100%;margin-bottom:8px;padding:6px 8px;border:1px solid var(--line);border-radius:6px;font-family:inherit';
    panel.appendChild(search);

    const allItems = [];
    const renderItems = (items, depth, container) => {
        items.forEach((item) => {
            const el = document.createElement('div');
            el.className = 'outline-item';
            el.style.paddingLeft = (8 + depth * 14) + 'px';
            el.textContent = item.title || '未命名目录项';
            el.dataset.title = item.title || '';
            el.onclick = () => gotoDest(item.dest);
            container.appendChild(el);
            allItems.push(el);
            if (item.items && item.items.length) {
                renderItems(item.items, depth + 1, container);
            }
        });
    };
    renderItems(outline, 0, panel);
    search.oninput = () => {
        const keyword = search.value.trim().toLowerCase();
        allItems.forEach((el) => {
            el.style.display = !keyword || (el.dataset.title || '').toLowerCase().includes(keyword) ? '' : 'none';
        });
    };
}

async function gotoDest(dest) {
    try {
        let destination = dest;
        if (typeof destination === 'string') {
            destination = await state.pdfDoc.getDestination(destination);
        }
        if (!destination) {
            return;
        }
        const pageIndex = await state.pdfDoc.getPageIndex(destination[0]);
        goTo(pageIndex + 1);
    } catch (e) {
        PM.toast('目录跳转失败', 'err');
    }
}

// ---------------------------------------------------------------- 书签

async function loadBookmarks() {
    try {
        state.bookmarks = await PM.request('/api/bookmarks?docId=' + docId);
        renderBookmarks();
    } catch (e) {
        PM.toast(e.message || '书签加载失败', 'err');
    }
}

function renderBookmarks() {
    const panel = $('panel-bookmarks');
    if (!state.bookmarks.length) {
        panel.innerHTML = '<div style="color:#6b7280;font-size:12px;line-height:1.7">暂无书签。翻到需要的页面后点击顶部“添加书签”。</div>';
        return;
    }
    panel.innerHTML = state.bookmarks.map((bm) =>
        '<div class="list-item"><div class="row1"><strong>第 ' + bm.pageNo + ' 页</strong>' +
        '<span style="color:#6b7280">' + PM.fmtDate(bm.createTime || '') + '</span></div>' +
        '<div class="note">' + PM.esc(bm.note || '（无备注）') + '</div>' +
        '<div class="ops"><a href="#" data-jump="' + bm.pageNo + '">跳转</a>' +
        '<a href="#" data-del="' + bm.bookmarkId + '" style="color:#c0392b">删除</a></div></div>'
    ).join('');
    panel.querySelectorAll('[data-jump]').forEach((el) => {
        el.onclick = (event) => {
            event.preventDefault();
            goTo(Number(el.dataset.jump));
        };
    });
    panel.querySelectorAll('[data-del]').forEach((el) => {
        el.onclick = async (event) => {
            event.preventDefault();
            const ok = await PM.confirm('确认删除该页面书签？');
            if (!ok) {
                return;
            }
            try {
                await PM.request('/api/bookmarks/' + el.dataset.del, { method: 'DELETE' });
                PM.toast('书签已删除', 'ok');
                await loadBookmarks();
            } catch (e) {
                PM.toast(e.message || '删除失败', 'err');
            }
        };
    });
}

async function addBookmark() {
    const note = prompt('为当前第 ' + state.pageNo + ' 页添加书签，可填写备注（可留空）：');
    if (note === null) {
        return;
    }
    try {
        await PM.request('/api/bookmarks', {
            method: 'POST',
            body: { docId: docId, pageNo: state.pageNo, note: note }
        });
        PM.toast('书签已保存（仅本人可见）', 'ok');
        await loadBookmarks();
    } catch (e) {
        PM.toast(e.message || '添加失败', 'err');
    }
}

// ---------------------------------------------------------------- 批注

async function loadAnnotations() {
    try {
        state.annotations = await PM.request('/api/annotations?docId=' + docId);
        renderAnnotations();
        renderAnnotationList();
    } catch (e) {
        PM.toast(e.message || '批注加载失败', 'err');
    }
}

function renderAnnotations() {
    annoLayer.innerHTML = '';
    const current = state.annotations.filter((a) => a.pageNo === state.pageNo);
    current.forEach((anno, index) => {
        const pin = document.createElement('div');
        pin.className = 'anno-pin';
        pin.textContent = String(index + 1);
        pin.style.left = ((anno.posX || 0) * 100) + '%';
        pin.style.top = ((anno.posY || 0) * 100) + '%';
        pin.title = anno.content;
        pin.onclick = (event) => {
            event.stopPropagation();
            openAnnotationModal(anno);
        };
        annoLayer.appendChild(pin);
    });
}

function renderAnnotationList() {
    const panel = $('panel-annos');
    if (!state.annotations.length) {
        panel.innerHTML = '<div style="color:#6b7280;font-size:12px;line-height:1.7">暂无批注。开启顶部“批注模式”后，在页面任意位置点击即可添加；批注仅本人可见，不修改原始 PDF。</div>';
        return;
    }
    panel.innerHTML = state.annotations.map((anno) =>
        '<div class="list-item"><div class="row1"><strong>第 ' + anno.pageNo + ' 页</strong>' +
        '<a href="#" data-jump="' + anno.pageNo + '">跳转</a></div>' +
        '<div class="note">' + PM.esc(anno.content) + '</div>' +
        '<div class="ops"><a href="#" data-edit="' + anno.annoId + '">编辑</a>' +
        '<a href="#" data-del="' + anno.annoId + '" style="color:#c0392b">删除</a></div></div>'
    ).join('');
    panel.querySelectorAll('[data-jump]').forEach((el) => {
        el.onclick = (event) => {
            event.preventDefault();
            goTo(Number(el.dataset.jump));
        };
    });
    panel.querySelectorAll('[data-edit]').forEach((el) => {
        el.onclick = (event) => {
            event.preventDefault();
            const anno = state.annotations.find((a) => a.annoId === Number(el.dataset.edit));
            if (anno) {
                openAnnotationModal(anno);
            }
        };
    });
    panel.querySelectorAll('[data-del]').forEach((el) => {
        el.onclick = async (event) => {
            event.preventDefault();
            const ok = await PM.confirm('确认删除该批注？');
            if (!ok) {
                return;
            }
            try {
                await PM.request('/api/annotations/' + el.dataset.del, { method: 'DELETE' });
                PM.toast('批注已删除', 'ok');
                await loadAnnotations();
            } catch (e) {
                PM.toast(e.message || '删除失败', 'err');
            }
        };
    });
}

function openAnnotationModal(anno) {
    let modal = null;
    modal = PM.openModal({
        title: '批注 · 第 ' + anno.pageNo + ' 页',
        body: '<div class="field"><label>批注内容</label>' +
            '<textarea id="annoContent" rows="4">' + PM.esc(anno.content) + '</textarea></div>' +
            '<button class="btn btn-danger btn-sm" id="delAnno" type="button">删除该批注</button>',
        okText: '保存修改',
        onOpen: (mask) => {
            mask.querySelector('#delAnno').onclick = async () => {
                const ok = await PM.confirm('确认删除该批注？');
                if (!ok) {
                    return;
                }
                try {
                    await PM.request('/api/annotations/' + anno.annoId, { method: 'DELETE' });
                    PM.toast('批注已删除', 'ok');
                    modal.close();
                    await loadAnnotations();
                } catch (e) {
                    PM.toast(e.message || '删除失败', 'err');
                }
            };
        },
        onOk: async (mask) => {
            const content = mask.querySelector('#annoContent').value.trim();
            if (!content) {
                throw { message: '批注内容不能为空' };
            }
            await PM.request('/api/annotations/' + anno.annoId, { method: 'PUT', body: { content: content } });
            PM.toast('批注已更新', 'ok');
            await loadAnnotations();
        }
    });
}

function toggleAnnoMode() {
    state.annoMode = !state.annoMode;
    annoLayer.classList.toggle('active', state.annoMode);
    $('readerHint').classList.toggle('hidden', !state.annoMode);
    $('annoBtn').style.background = state.annoMode ? 'rgba(255,255,255,.34)' : '';
}

async function onPageClick(event) {
    if (!state.annoMode) {
        return;
    }
    const rect = canvas.getBoundingClientRect();
    const x = (event.clientX - rect.left) / rect.width;
    const y = (event.clientY - rect.top) / rect.height;
    if (x < 0 || x > 1 || y < 0 || y > 1) {
        return;
    }
    const draftKey = 'pm_anno_draft_' + docId + '_' + state.pageNo + '_' +
        Number(x.toFixed(4)) + '_' + Number(y.toFixed(4));
    let timer = null;
    let modal = null;
    modal = PM.openModal({
        title: '批注 · 第 ' + state.pageNo + ' 页',
        body: '<div class="field"><label>批注内容（每 30 秒自动保存草稿，仅本人可见）</label>' +
            '<textarea id="newAnnoContent" rows="4" placeholder="输入批注内容"></textarea></div>' +
            '<div style="font-size:12px;color:#6b7280" id="annoDraftTip"></div>',
        okText: '保存批注',
        onOpen: (mask) => {
            const textarea = mask.querySelector('#newAnnoContent');
            const tip = mask.querySelector('#annoDraftTip');
            const saved = localStorage.getItem(draftKey);
            if (saved) {
                textarea.value = saved;
                tip.textContent = '已恢复上次未提交的草稿';
            }
            const saveDraft = () => {
                if (textarea.value.trim()) {
                    localStorage.setItem(draftKey, textarea.value);
                    tip.textContent = '草稿已自动保存于 ' + new Date().toLocaleTimeString();
                }
            };
            timer = setInterval(saveDraft, 30000);
            textarea.addEventListener('blur', saveDraft);
            window.addEventListener('beforeunload', saveDraft, { once: true });
        },
        onOk: async (mask) => {
            const content = mask.querySelector('#newAnnoContent').value.trim();
            if (!content) {
                throw { message: '批注内容不能为空' };
            }
            await PM.request('/api/annotations', {
                method: 'POST',
                body: {
                    docId: docId,
                    pageNo: state.pageNo,
                    posX: Number(x.toFixed(4)),
                    posY: Number(y.toFixed(4)),
                    content: content
                }
            });
            localStorage.removeItem(draftKey);
            if (timer) {
                clearInterval(timer);
            }
            PM.toast('批注已保存（仅本人可见）', 'ok');
            await loadAnnotations();
        }
    });
    const cleanup = () => {
        if (timer) {
            clearInterval(timer);
            timer = null;
        }
    };
    const cancel = modal.el.querySelector('[data-close]');
    if (cancel) {
        cancel.addEventListener('click', cleanup, { once: true });
    }
    modal.el.querySelector('.close').addEventListener('click', cleanup, { once: true });
}

// ---------------------------------------------------------------- OCR / 打印 / 下载

async function doOcr() {
    if (!PM.permissions.canEdit) {
        PM.toast('当前角色无编辑权限，无法触发 OCR', 'err');
        return;
    }
    const total = state.pdfDoc ? state.pdfDoc.numPages : (state.meta ? state.meta.pageCount : 0);
    PM.openModal({
        title: 'OCR 识别设置',
        footer: false,
        body:
            '<div class="field"><label>起始页（留空从第 1 页开始）</label>' +
            '<input id="ocrFrom" type="number" min="1" max="' + (total || 1) + '"></div>' +
            '<div class="field"><label>结束页（留空到最后一页，共 ' + (total || '?') + ' 页）</label>' +
            '<input id="ocrTo" type="number" min="1" max="' + (total || 1) + '"></div>' +
            '<div id="ocrProgress" style="font-size:12px;line-height:1.8;color:#4b5563;margin:8px 0">' +
            '识别会逐页执行，期间可继续阅读；已完成页会保留。</div>' +
            '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
            '<button class="btn btn-primary btn-sm" type="button" id="ocrStart">开始识别</button>' +
            '<button class="btn btn-ghost btn-sm" type="button" id="ocrCancel">取消任务</button>' +
            '<button class="btn btn-ghost btn-sm" type="button" id="ocrExport">导出文本</button>' +
            '<button class="btn btn-ghost btn-sm" type="button" id="ocrClose">关闭</button>' +
            '</div>',
        onOpen: (mask) => {
            mask.querySelector('#ocrClose').onclick = () => mask.remove();
            mask.querySelector('#ocrStart').onclick = async () => {
                try {
                    const body = {};
                    const from = Number(mask.querySelector('#ocrFrom').value);
                    const to = Number(mask.querySelector('#ocrTo').value);
                    if (from) {
                        body.pageFrom = from;
                    }
                    if (to) {
                        body.pageTo = to;
                    }
                    $('statusTip').textContent = 'OCR 任务提交中…';
                    const status = await PM.request('/api/documents/' + docId + '/ocr', {
                        method: 'POST', body: body
                    });
                    updateOcrStatus(status, mask.querySelector('#ocrProgress'));
                    pollOcr(mask.querySelector('#ocrProgress'));
                } catch (e) {
                    PM.toast(e.message || 'OCR 触发失败', 'err');
                }
            };
            mask.querySelector('#ocrCancel').onclick = async () => {
                try {
                    const status = await PM.request('/api/documents/' + docId + '/ocr/cancel', {
                        method: 'POST'
                    });
                    updateOcrStatus(status, mask.querySelector('#ocrProgress'));
                } catch (e) {
                    PM.toast(e.message || '取消失败', 'err');
                }
            };
            mask.querySelector('#ocrExport').onclick = async () => {
                try {
                    const resp = await PM.request('/api/documents/' + docId + '/ocr/text', { raw: true });
                    const blob = await resp.blob();
                    const url = URL.createObjectURL(blob);
                    const a = document.createElement('a');
                    a.href = url;
                    a.download = 'ocr-' + docId + '.txt';
                    a.click();
                    setTimeout(() => URL.revokeObjectURL(url), 3000);
                } catch (e) {
                    PM.toast(e.message || '该文档还没有可导出的 OCR 文本', 'err');
                }
            };
        }
    });
}

function updateOcrStatus(status, target) {
    if (!status) {
        return;
    }
    const text = $('statusTip');
    const progressEl = target || $('ocrProgress');
    let message = status.message || '';
    if (status.state === 'RUNNING') {
        message = 'OCR 识别中：' + (status.progressPercent || 0) + '%（' +
            (status.donePages || 0) + '/' + (status.totalPages || status.pageCount || 0) + ' 页）';
    } else if (status.state === 'SUCCESS') {
        message = 'OCR 完成，共 ' + status.pageCount + ' 页文本，可被全文检索';
        PM.toast('OCR 识别完成：' + status.pageCount + ' 页文本已入库', 'ok');
    } else if (status.state === 'CANCELLED') {
        message = 'OCR 已取消，已完成页的结果已保留';
    } else if (status.state === 'FAILED') {
        message = 'OCR 失败：' + (status.message || '可稍后重试');
        PM.toast(message, 'err');
    }
    if (text) {
        text.textContent = message;
    }
    if (progressEl) {
        progressEl.textContent = message + (status.currentPage ? '，正在处理第 ' + status.currentPage + ' 页' : '');
    }
}

let ocrTimer = null;

async function pollOcr(progressEl) {
    state.ocrPolling = 0;
    if (ocrTimer) {
        clearInterval(ocrTimer);
    }
    ocrTimer = setInterval(async () => {
        state.ocrPolling++;
        if (state.ocrPolling > 400 || !state.pdfDoc) {
            clearInterval(ocrTimer);
            return;
        }
        try {
            const status = await PM.request('/api/documents/' + docId + '/ocr');
            updateOcrStatus(status, progressEl);
            if (status.state === 'SUCCESS' || status.state === 'FAILED' || status.state === 'CANCELLED') {
                clearInterval(ocrTimer);
            }
        } catch (e) {
            clearInterval(ocrTimer);
        }
    }, 1500);
}

async function openPrintModal() {
    if (!PM.permissions.canPrint) {
        PM.toast('当前角色无打印权限', 'err');
        return;
    }
    PM.openModal({
        title: '打印预览设置',
        body: '<div class="field"><label>页码范围（留空表示全部，共 ' + (state.pdfDoc ? state.pdfDoc.numPages : '?') + ' 页）</label>' +
            '<input id="rdPrintRange" placeholder="如：1-3 或 1,3,5"></div>' +
            '<div class="field"><label>打印份数</label><input id="rdPrintCopies" type="number" min="1" max="99" value="1"></div>',
        okText: '打开打印预览',
        onOk: async (mask) => {
            const range = mask.querySelector('#rdPrintRange').value.trim();
            const copies = Math.max(1, Math.min(99, Number(mask.querySelector('#rdPrintCopies').value) || 1));
            await doPrint(range, copies, false);
        }
    });
}

function parsePages(range, total) {
    if (!range) {
        return Array.from({ length: total }, (_, i) => i + 1);
    }
    const pages = [];
    range.split(',').forEach((part) => {
        const item = part.trim();
        if (!item) {
            return;
        }
        if (item.indexOf('-') >= 0) {
            const bounds = item.split('-');
            const from = Number(bounds[0]);
            const to = Number(bounds[1]);
            for (let i = Math.max(1, from); i <= Math.min(total, to); i++) {
                if (pages.indexOf(i) < 0) {
                    pages.push(i);
                }
            }
        } else {
            const page = Number(item);
            if (page >= 1 && page <= total && pages.indexOf(page) < 0) {
                pages.push(page);
            }
        }
    });
    return pages;
}

async function doPrint(range, copies, skipCheck) {
    if (!state.pdfDoc) {
        PM.toast('文档尚未加载完成，请稍后再打印', 'err');
        return;
    }
    const total = state.pdfDoc.numPages;
    const pages = parsePages(range, total);
    if (!pages.length) {
        PM.toast('打印页码范围不合法，请使用 1-5 或 1,3,5 形式', 'err');
        return;
    }
    if (!skipCheck) {
        try {
            await PM.request('/api/documents/' + docId + '/print', {
                method: 'POST',
                body: { pageRange: range || '', copies: copies || 1 }
            });
        } catch (e) {
            PM.toast(e.message || '当前角色无打印权限', 'err');
            return;
        }
    }
    // 不再把打印页放进 window.open 的弹窗：弹窗中的打印快照在部分浏览器/打印驱动下
    // 只稳定输出第一页，第二页起会变成空白。改为在当前阅读器文档里建立隐藏的打印层，
    // 由 @media print 只显示打印层，再调用当前窗口的 window.print()。
    let style = document.getElementById('pmPrintStyle');
    if (!style) {
        style = document.createElement('style');
        style.id = 'pmPrintStyle';
        style.textContent =
            '@media print {' +
            '@page{margin:10mm}' +
            'html,body{margin:0!important;padding:0!important;background:#fff!important;' +
            'height:auto!important;min-height:0!important;overflow:visible!important}' +
            'body>*:not(#pmPrintLayer){display:none!important}' +
            '#pmPrintLayer{display:block!important;position:static!important;' +
            'width:auto!important;height:auto!important;overflow:visible!important}' +
            '#pmPrintLayer .pm-print-tip{font:12px sans-serif;padding:4mm;color:#374151;background:#fff}' +
            '#pmPrintLayer img{display:block!important;width:100%!important;max-width:100%!important;' +
            'height:auto!important;margin:0 auto 4mm!important;background:#fff;' +
            'page-break-after:always;break-after:page}' +
            '#pmPrintLayer img:last-of-type{page-break-after:auto!important;break-after:auto!important;' +
            'margin-bottom:0!important}' +
            '}';
        document.head.appendChild(style);
    }

    const oldLayer = document.getElementById('pmPrintLayer');
    if (oldLayer) {
        oldLayer.remove();
    }
    const layer = document.createElement('div');
    layer.id = 'pmPrintLayer';
    layer.style.display = 'none';
    const tip = document.createElement('div');
    tip.className = 'pm-print-tip';
    tip.textContent = '《' + (state.meta && state.meta.fileName ? state.meta.fileName : '') +
        '》 打印页码：' + pages.join(',') + '，份数：' + (copies || 1);
    layer.appendChild(tip);
    document.body.appendChild(layer);

    const pageImages = [];
    for (const pageNo of pages) {
        const page = await state.pdfDoc.getPage(pageNo);
        const viewport = page.getViewport({ scale: 1.5 });
        const target = document.createElement('canvas');
        target.width = Math.floor(viewport.width);
        target.height = Math.floor(viewport.height);
        await page.render({ canvasContext: target.getContext('2d'), viewport: viewport }).promise;
        const img = document.createElement('img');
        img.src = target.toDataURL('image/jpeg', 0.92);
        layer.appendChild(img);
        pageImages.push(img);
    }
    await Promise.all(pageImages.map((img) => img.decode ? img.decode().catch(() => {}) : Promise.resolve()));
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));

    let cleaned = false;
    const cleanup = () => {
        if (cleaned) {
            return;
        }
        cleaned = true;
        const current = document.getElementById('pmPrintLayer');
        if (current) {
            current.remove();
        }
    };
    setTimeout(() => {
        window.focus();
        window.print();
    }, 500);
    // 不监听 afterprint：部分浏览器在打印预览刚打开时就触发 afterprint，
    // 提前删掉打印层会让后续页重新变成空白。隐藏层不影响阅读，延迟统一清理。
    setTimeout(cleanup, 60000);
}

async function doDownload() {
    if (!PM.permissions.canDownload) {
        PM.toast('当前角色无下载权限', 'err');
        return;
    }
    try {
        const resp = await PM.request('/api/documents/' + docId + '/download', { raw: true });
        const contentType = resp.headers.get('Content-Type') || '';
        if (contentType.indexOf('application/json') >= 0) {
            const json = await resp.json();
            throw { message: json.message || '下载失败' };
        }
        const blob = await resp.blob();
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = state.meta && state.meta.fileName ? state.meta.fileName : 'document.pdf';
        document.body.appendChild(link);
        link.click();
        link.remove();
        setTimeout(() => URL.revokeObjectURL(url), 2000);
        PM.toast('已开始下载', 'ok');
    } catch (e) {
        PM.toast(e.message || '下载失败', 'err');
    }
}
