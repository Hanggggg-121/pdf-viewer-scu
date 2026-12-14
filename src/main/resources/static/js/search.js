(function () {
    'use strict';

    PM.requireLogin();

    const $ = (id) => document.getElementById(id);
    const state = { page: 1, size: 10, list: [] };
    const HISTORY_KEY = 'pm_search_history';
    const SAVED_KEY = 'pm_search_saved';

    document.addEventListener('DOMContentLoaded', init);

    async function init() {
        await loadOptions();
        $('searchMode').onchange = updateKeywordLabel;
        updateKeywordLabel();
        $('searchBtn').onclick = () => {
            state.page = 1;
            doSearch();
        };
        if ($('saveSearchBtn')) {
            $('saveSearchBtn').onclick = saveCondition;
        }
        if ($('clearSearchHistoryBtn')) {
            $('clearSearchHistoryBtn').onclick = () => {
                localStorage.removeItem(HISTORY_KEY);
                renderRecent();
            };
        }
        $('searchKeyword').addEventListener('keydown', (event) => {
            if (event.key === 'Enter') {
                state.page = 1;
                doSearch();
            }
        });
        renderRecent();
    }

    function updateKeywordLabel() {
        const mode = $('searchMode').value;
        const label = $('searchKeywordLabel');
        const input = $('searchKeyword');
        if (mode === 'fulltext') {
            label.textContent = '全文关键词';
            input.placeholder = '如：软件工程；多个关键词用空格分隔';
        } else if (mode === 'tag') {
            label.textContent = '标签名称';
            input.placeholder = '如：待复核';
        } else {
            label.textContent = '文件名关键字';
            input.placeholder = '如：合同；多个关键词用空格分隔';
        }
    }

    async function loadOptions() {
        try {
            const [cats, tags] = await Promise.all([
                PM.request('/api/categories'),
                PM.request('/api/tags')
            ]);
            fill('searchCategory', cats, 'catId', 'catName', '全部分类');
            fill('searchTag', tags, 'tagId', 'tagName', '全部标签');
        } catch (e) {
            PM.toast(e.message || '分类标签加载失败', 'err');
        }
    }

    function fill(id, list, idKey, nameKey, placeholder) {
        const el = $(id);
        if (!el) {
            return;
        }
        el.innerHTML = '<option value="">' + placeholder + '</option>' +
            list.map((item) => '<option value="' + item[idKey] + '">' + PM.esc(item[nameKey]) + '</option>').join('');
    }

    function selectedTags() {
        const el = $('searchTag');
        if (!el) {
            return [];
        }
        return Array.from(el.selectedOptions || []).map((option) => option.value).filter(Boolean);
    }

    function currentCondition() {
        return {
            mode: $('searchMode').value,
            keyword: $('searchKeyword').value.trim(),
            matchMode: $('searchMatchMode') ? $('searchMatchMode').value : 'OR',
            categoryId: $('searchCategory').value,
            tagIds: selectedTags(),
            uploader: $('searchUploader').value.trim(),
            startTime: $('searchStart').value,
            endTime: $('searchEnd').value,
            minSizeMb: $('searchMinSize') ? $('searchMinSize').value : '',
            maxSizeMb: $('searchMaxSize') ? $('searchMaxSize').value : '',
            includeSubcategories: $('searchSubcategories') ? $('searchSubcategories').checked : false,
            sort: $('searchSort').value
        };
    }

    function paramsOf(condition, page) {
        const params = new URLSearchParams();
        params.set('type', condition.mode);
        params.set('mode', 'meta');
        params.set('page', page);
        params.set('size', state.size);
        if (condition.keyword) {
            params.set('keyword', condition.keyword);
        }
        if (condition.matchMode) {
            params.set('matchMode', condition.matchMode);
        }
        if (condition.categoryId) {
            params.set('categoryId', condition.categoryId);
        }
        if (condition.includeSubcategories) {
            params.set('includeSubcategories', 'true');
        }
        (condition.tagIds || []).forEach((tagId) => params.append('tagIds', tagId));
        if (condition.uploader) {
            params.set('uploader', condition.uploader);
        }
        if (condition.startTime) {
            params.set('startTime', condition.startTime);
        }
        if (condition.endTime) {
            params.set('endTime', condition.endTime);
        }
        if (condition.minSizeMb) {
            params.set('minSizeMb', condition.minSizeMb);
        }
        if (condition.maxSizeMb) {
            params.set('maxSizeMb', condition.maxSizeMb);
        }
        params.set('sort', condition.sort);
        params.set('order', condition.sort === 'fileName' ? 'asc' : 'desc');
        return params;
    }

    async function doSearch() {
        const condition = currentCondition();
        const params = paramsOf(condition, state.page);
        try {
            const data = await PM.request('/api/search?' + params.toString());
            state.list = data.list || [];
            render(data);
            if (condition.keyword || condition.categoryId || condition.tagIds.length) {
                remember(condition);
            }
        } catch (e) {
            PM.toast(e.message || '检索失败', 'err');
        }
    }

    function remember(condition) {
        const history = readJson(HISTORY_KEY);
        const label = labelOf(condition);
        const item = { label: label, condition: condition, time: Date.now() };
        const next = [item].concat(history.filter((old) => labelOf(old.condition) !== label)).slice(0, 8);
        localStorage.setItem(HISTORY_KEY, JSON.stringify(next));
        renderRecent();
    }

    function saveCondition() {
        const condition = currentCondition();
        if (!condition.keyword && !condition.categoryId && !condition.tagIds.length) {
            PM.toast('请先输入关键词或选择筛选条件', 'err');
            return;
        }
        const name = prompt('为这条检索条件命名：', labelOf(condition));
        if (!name || !name.trim()) {
            return;
        }
        const saved = readJson(SAVED_KEY);
        saved.unshift({ name: name.trim(), condition: condition, time: Date.now() });
        localStorage.setItem(SAVED_KEY, JSON.stringify(saved.slice(0, 10)));
        PM.toast('检索条件已保存', 'ok');
        renderRecent();
    }

    function labelOf(condition) {
        const parts = [];
        if (condition.keyword) {
            parts.push(condition.keyword);
        }
        if (condition.categoryId) {
            const cat = Array.from($('searchCategory').options).find((o) => o.value === condition.categoryId);
            if (cat) {
                parts.push(cat.textContent);
            }
        }
        (condition.tagIds || []).forEach((tagId) => {
            const tag = Array.from($('searchTag').options).find((o) => o.value === tagId);
            if (tag) {
                parts.push(tag.textContent);
            }
        });
        return parts.join(' / ') || '全部文档';
    }

    function readJson(key) {
        try {
            return JSON.parse(localStorage.getItem(key) || '[]');
        } catch (e) {
            return [];
        }
    }

    function renderRecent() {
        const el = $('searchRecent');
        if (!el) {
            return;
        }
        const history = readJson(HISTORY_KEY).slice(0, 5);
        const saved = readJson(SAVED_KEY).slice(0, 5);
        const chips = [];
        if (saved.length) {
            chips.push('<strong>已保存：</strong>');
            saved.forEach((item, index) => {
                chips.push('<button type="button" class="btn btn-ghost btn-sm" data-saved="' + index + '">' +
                    PM.esc(item.name) + '</button>');
            });
        }
        if (history.length) {
            chips.push('<strong style="margin-left:8px">最近：</strong>');
            history.forEach((item, index) => {
                chips.push('<button type="button" class="btn btn-ghost btn-sm" data-history="' + index + '">' +
                    PM.esc(item.label) + '</button>');
            });
        }
        el.innerHTML = chips.join(' ');
        el.querySelectorAll('[data-history]').forEach((btn) => {
            btn.onclick = () => applyCondition(history[Number(btn.dataset.history)].condition);
        });
        el.querySelectorAll('[data-saved]').forEach((btn) => {
            btn.onclick = () => applyCondition(saved[Number(btn.dataset.saved)].condition);
        });
    }

    function applyCondition(condition) {
        $('searchMode').value = condition.mode || 'fulltext';
        $('searchKeyword').value = condition.keyword || '';
        if ($('searchMatchMode')) {
            $('searchMatchMode').value = condition.matchMode || 'OR';
        }
        $('searchCategory').value = condition.categoryId || '';
        Array.from($('searchTag').options).forEach((option) => {
            option.selected = (condition.tagIds || []).includes(option.value);
        });
        $('searchUploader').value = condition.uploader || '';
        $('searchStart').value = condition.startTime || '';
        $('searchEnd').value = condition.endTime || '';
        if ($('searchMinSize')) {
            $('searchMinSize').value = condition.minSizeMb || '';
        }
        if ($('searchMaxSize')) {
            $('searchMaxSize').value = condition.maxSizeMb || '';
        }
        if ($('searchSubcategories')) {
            $('searchSubcategories').checked = !!condition.includeSubcategories;
        }
        $('searchSort').value = condition.sort || 'uploadTime';
        updateKeywordLabel();
        state.page = 1;
        doSearch();
    }

    function render(data) {
        const tbody = $('searchTbody');
        if (!state.list.length) {
            tbody.innerHTML = '<tr><td colspan="7" class="empty">暂无结果，请调整关键词或筛选条件</td></tr>';
        } else {
            tbody.innerHTML = state.list.map((doc) => {
                const tags = (doc.tags || []).map((t) => '<span class="tag">' + PM.esc(t.tagName) + '</span>').join('');
                const highlight = doc.highlight
                    ? '<div style="font-size:12px;color:#4b5563;line-height:1.6;max-width:320px">' +
                    doc.highlight + (doc.hitPage ? ' <span style="color:#9aa4b2">（第 ' + doc.hitPage + ' 页）</span>' : '') +
                    '</div>'
                    : '<span style="color:#9aa4b2">-</span>';
                let actions = '<button class="btn btn-ghost btn-sm" data-act="read" data-id="' + doc.docId + '">阅读</button>';
                if (PM.permissions.canDownload) {
                    actions += '<button class="btn btn-ghost btn-sm" data-act="download" data-id="' + doc.docId + '">下载</button>';
                }
                return '<tr>' +
                    '<td>' + PM.esc(doc.fileName) + '</td>' +
                    '<td>' + PM.esc(doc.categoryName || '-') + '</td>' +
                    '<td>' + (tags || '-') + '</td>' +
                    '<td>' + (doc.pageCount || 0) + '</td>' +
                    '<td>' + PM.fmtDate(doc.uploadTime) + '</td>' +
                    '<td>' + highlight + '</td>' +
                    '<td class="actions">' + actions + '</td>' +
                    '</tr>';
            }).join('');
        }
        tbody.onclick = async (event) => {
            const btn = event.target.closest('button[data-act]');
            if (!btn) {
                return;
            }
            const doc = state.list.find((d) => d.docId === Number(btn.dataset.id));
            if (!doc) {
                return;
            }
            if (btn.dataset.act === 'read') {
                window.open('reader.html?docId=' + doc.docId, '_blank');
            } else {
                await window.APP.downloadDoc(doc);
            }
        };
        window.APP.renderPager('searchPager', data, (page) => {
            state.page = page;
            doSearch();
        });
        const modeText = { fulltext: '全文检索', filename: '文件名检索', tag: '标签检索' }[$('searchMode').value] || '检索';
        $('searchMeta').textContent = '共 ' + (data.total || 0) + ' 条结果 · ' + modeText +
            ' · 耗时 ' + (data.elapsedMs || 0) + ' ms';
    }
})();
