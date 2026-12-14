(function () {
    'use strict';

    PM.requireLogin();

    const $ = (id) => document.getElementById(id);
    const state = {
        page: 1,
        size: 10,
        categories: [],
        tags: [],
        docs: [],
        selectedDocs: new Set(),
        permPage: 1,
        logPage: 1
    };

    document.addEventListener('DOMContentLoaded', init);

    async function init() {
        try {
            await PM.refresh();
        } catch (e) {
            // 刷新会话失败时沿用本地缓存，页面其余功能仍可使用
        }
        renderUser();
        buildNav();
        bindEvents();
        showView('docs');
        await loadTaxonomy();
        restoreListState();
        await loadDocs();
        loadStats();
        renderRecentReading();
    }

    function renderRecentReading() {
        const el = $('recentReading');
        if (!el) {
            return;
        }
        const items = [];
        for (let i = 0; i < localStorage.length; i++) {
            const key = localStorage.key(i);
            if (!key || key.indexOf('pm_read_progress_') !== 0) {
                continue;
            }
            try {
                const value = JSON.parse(localStorage.getItem(key) || 'null');
                if (value && value.page) {
                    items.push(Object.assign({ docId: Number(key.replace('pm_read_progress_', '')) }, value));
                }
            } catch (e) {
                // 忽略损坏的进度记录
            }
        }
        if (!items.length) {
            el.textContent = '';
            return;
        }
        items.sort((a, b) => (b.time || 0) - (a.time || 0));
        el.innerHTML = '<strong>最近阅读：</strong>' + items.slice(0, 4).map((item) =>
            '<button type="button" class="btn btn-ghost btn-sm" data-recent="' + item.docId + '">' +
            PM.esc(item.title || ('文档 ' + item.docId)) + '（第 ' + item.page + ' 页）</button>'
        ).join(' ');
        el.querySelectorAll('[data-recent]').forEach((btn) => {
            btn.onclick = () => {
                rememberListState();
                window.open('reader.html?docId=' + btn.dataset.recent, '_blank');
            };
        });
    }

    function rememberListState() {
        try {
            sessionStorage.setItem('pm_list_return', JSON.stringify({
                query: {
                    keyword: $('docKeyword').value,
                    categoryId: $('docCategory').value,
                    tagId: $('docTag').value,
                    uploader: $('docUploader').value,
                    sort: $('docSort').value,
                    status: $('docStatus').value,
                    includeArchived: $('includeArchived').checked
                },
                page: state.page
            }));
        } catch (e) {
            // 忽略浏览器存储异常
        }
    }

    function restoreListState() {
        if (new URLSearchParams(location.search).get('return') !== '1') {
            return;
        }
        try {
            const saved = JSON.parse(sessionStorage.getItem('pm_list_return') || 'null');
            if (!saved) {
                return;
            }
            $('docKeyword').value = saved.query.keyword || '';
            $('docCategory').value = saved.query.categoryId || '';
            $('docTag').value = saved.query.tagId || '';
            $('docUploader').value = saved.query.uploader || '';
            $('docSort').value = saved.query.sort || 'uploadTime';
            $('docStatus').value = saved.query.status || '';
            $('includeArchived').checked = !!saved.query.includeArchived;
            state.page = saved.page || 1;
        } catch (e) {
            // 恢复失败时使用默认筛选
        }
    }

    // ------------------------------------------------------------ 头部与导航

    function renderUser() {
        const name = PM.user.realName || PM.user.userName;
        $('userInfo').innerHTML = PM.esc(name) +
            ' <span class="badge">' + PM.esc(PM.roleText(PM.user.role)) + '</span>';
    }

    function buildNav() {
        const items = [
            { key: 'docs', label: '文档列表' },
            { key: 'search', label: '检索与全文搜索' },
            { key: 'profile', label: '个人资料' },
            { key: 'mylogs', label: '我的操作记录' }
        ];
        if (PM.isDocAdmin()) {
            items.push({ key: 'taxonomy', label: '分类与标签' });
            items.push({ key: 'archive', label: '归档文档' });
        }
        if (PM.isAdmin()) {
            items.push({ key: 'users', label: '用户管理' });
            items.push({ key: 'permissions', label: '权限矩阵' });
            items.push({ key: 'logs', label: '操作日志' });
        }
        $('nav').innerHTML = items.map((item) =>
            '<button type="button" data-view="' + item.key + '">' + item.label + '</button>'
        ).join('');
        $('nav').querySelectorAll('button').forEach((btn) => {
            btn.onclick = () => showView(btn.dataset.view);
        });
    }

    function showView(name) {
        document.querySelectorAll('.view').forEach((v) => v.classList.add('hidden'));
        const view = document.getElementById('view-' + name);
        if (view) {
            view.classList.remove('hidden');
        }
        $('nav').querySelectorAll('button').forEach((btn) => {
            btn.classList.toggle('active', btn.dataset.view === name);
        });
        if (name === 'permissions') {
            loadPermissions();
        }
        if (name === 'logs') {
            loadLogs(1);
        }
        if (name === 'mylogs') {
            loadMyLogs(1);
        }
        if (name === 'taxonomy') {
            renderTaxonomy();
        }
        if (name === 'archive') {
            loadArchive(1);
        }
        if (name === 'profile') {
            fillProfile();
        }
        if (name === 'users') {
            loadUsers(1);
        }
    }

    // ------------------------------------------------------------ 事件绑定

    function bindEvents() {
        $('logoutBtn').onclick = async () => {
            try {
                await PM.request('/api/auth/logout', { method: 'POST' });
            } catch (e) {
                // 忽略退出异常
            }
            PM.clearSession();
            location.href = 'index.html';
        };
        $('uploadBtn').onclick = openUploadModal;
        if (!PM.permissions.canEdit) {
            const uploadBtn = $('uploadBtn');
            uploadBtn.disabled = true;
            uploadBtn.title = '当前账号无上传权限，请退出后使用 admin 或 docadmin 登录';
            const hint = $('uploadHint');
            if (hint) {
                hint.textContent = '当前账号无上传权限，请用管理员账号登录';
                hint.hidden = false;
            }
        }
        $('docSearchBtn').onclick = () => {
            state.page = 1;
            loadDocs();
        };
        $('docResetBtn').onclick = () => {
            $('docKeyword').value = '';
            $('docCategory').value = '';
            $('docTag').value = '';
            $('docUploader').value = '';
            $('docSort').value = 'uploadTime';
            $('docStatus').value = '';
            $('includeArchived').checked = false;
            state.page = 1;
            loadDocs();
        };
        $('docTbody').addEventListener('click', onDocAction);
        $('docTbody').addEventListener('change', onDocCheck);
        if ($('docCheckAll')) {
            $('docCheckAll').onchange = () => togglePageSelection($('docCheckAll').checked);
        }
        if ($('docHeadCheck')) {
            $('docHeadCheck').onchange = () => togglePageSelection($('docHeadCheck').checked);
        }
        if ($('batchDownloadBtn')) {
            $('batchDownloadBtn').onclick = batchDownload;
        }
        if ($('batchArchiveBtn')) {
            $('batchArchiveBtn').onclick = () => batchArchive(true);
        }
        if ($('batchUnarchiveBtn')) {
            $('batchUnarchiveBtn').onclick = () => batchArchive(false);
        }
        if ($('batchCategoryBtn')) {
            $('batchCategoryBtn').onclick = batchCategory;
        }
        if ($('batchTagBtn')) {
            $('batchTagBtn').onclick = batchTag;
        }
        if (!PM.permissions.canEdit) {
            ['batchArchiveBtn', 'batchUnarchiveBtn', 'batchCategoryBtn', 'batchTagBtn'].forEach((id) => {
                const btn = $(id);
                if (btn) {
                    btn.disabled = true;
                    btn.title = '当前角色无编辑权限';
                }
            });
        }
        if (!PM.permissions.canDownload && $('batchDownloadBtn')) {
            $('batchDownloadBtn').disabled = true;
            $('batchDownloadBtn').title = '当前角色无下载权限';
        }
        $('addCatBtn').onclick = addCategory;
        $('addTagBtn').onclick = addTag;
        $('catTbody').addEventListener('click', onCategoryAction);
        $('tagTbody').addEventListener('click', onTagAction);
        $('logRefreshBtn').onclick = () => loadLogs(1);
        $('myLogRefreshBtn').onclick = () => loadMyLogs(1);
        $('saveProfileBtn').onclick = saveProfile;
        if ($('changePwdBtn')) {
            $('changePwdBtn').onclick = changePassword;
        }
        if ($('logExportBtn')) {
            $('logExportBtn').onclick = exportLogs;
        }
        if ($('archiveBatchBtn')) {
            $('archiveBatchBtn').onclick = batchUnarchive;
        }
        if ($('archiveCheckAll')) {
            $('archiveCheckAll').onchange = () => {
                $('archiveTbody').querySelectorAll('.archive-check').forEach((box) => {
                    box.checked = $('archiveCheckAll').checked;
                });
            };
        }
        $('userSearchBtn').onclick = () => loadUsers(1);
        $('addUserBtn').onclick = openAddUser;
        $('userTbody').addEventListener('click', onUserAction);
    }

    // ------------------------------------------------------------ 分类 / 标签数据

    async function loadTaxonomy() {
        try {
            const [cats, tags] = await Promise.all([
                PM.request('/api/categories'),
                PM.request('/api/tags')
            ]);
            state.categories = cats || [];
            state.tags = tags || [];
            fillSelect('docCategory', state.categories, '全部分类');
            fillSelect('docTag', state.tags, '全部标签');
            fillSelect('searchCategory', state.categories, '全部分类');
            fillSelect('searchTag', state.tags, '全部标签');
            fillSelect('catParent', state.categories, '无（一级分类）');
            renderTaxonomy();
        } catch (e) {
            PM.toast(e.message || '加载分类标签失败', 'err');
        }
    }

    function fillSelect(id, list, placeholder) {
        const el = $(id);
        if (!el) {
            return;
        }
        const current = el.value;
        let html = '<option value="">' + placeholder + '</option>';
        list.forEach((item) => {
            const value = item.catId !== undefined ? item.catId : item.tagId;
            const label = item.catName !== undefined ? item.catName : item.tagName;
            html += '<option value="' + value + '">' + PM.esc(label) + '</option>';
        });
        el.innerHTML = html;
        if (current) {
            el.value = current;
        }
    }

    function renderTaxonomy() {
        const manager = PM.isDocAdmin();
        const catMap = {};
        state.categories.forEach((c) => { catMap[c.catId] = c.catName; });
        const rootCats = state.categories.filter((c) => !c.parentId);
        let rows = '';
        const appendRow = (cat, depth) => {
            const prefix = depth > 0 ? '　└ ' : '';
            rows += '<tr>' +
                '<td>' + prefix + PM.esc(cat.catName) + '</td>' +
                '<td>' + PM.esc(cat.parentId ? (catMap[cat.parentId] || '-') : '-') + '</td>' +
                '<td>' + (cat.docCount || 0) + '</td>' +
                '<td class="actions">' +
                (manager ? '<button class="btn btn-ghost btn-sm" data-act="rename" data-id="' + cat.catId + '">重命名</button>' +
                    '<button class="btn btn-ghost btn-sm" data-act="move" data-id="' + cat.catId + '">移动</button>' +
                    '<button class="btn btn-danger btn-sm" data-act="delete" data-id="' + cat.catId + '">删除</button>' : '-') +
                '</td></tr>';
            state.categories.filter((c) => c.parentId === cat.catId)
                .forEach((child) => appendRow(child, depth + 1));
        };
        rootCats.forEach((cat) => appendRow(cat, 0));
        if (!rows) {
            rows = '<tr><td colspan="4" class="empty">暂无分类</td></tr>';
        }
        $('catTbody').innerHTML = rows;

        let tagRows = '';
        state.tags.forEach((tag) => {
            tagRows += '<tr>' +
                '<td>' + PM.esc(tag.tagName) + '</td>' +
                '<td>' + (tag.docCount || 0) + '</td>' +
                '<td class="actions">' + (manager
                    ? '<button class="btn btn-ghost btn-sm" data-act="rename" data-id="' + tag.tagId + '">重命名</button>' +
                    '<button class="btn btn-ghost btn-sm" data-act="merge" data-id="' + tag.tagId + '">合并</button>' +
                    '<button class="btn btn-danger btn-sm" data-act="delete" data-id="' + tag.tagId + '">删除</button>'
                    : '-') + '</td></tr>';
        });
        if (!tagRows) {
            tagRows = '<tr><td colspan="3" class="empty">暂无标签</td></tr>';
        }
        $('tagTbody').innerHTML = tagRows;

        if (!manager) {
            $('catName').disabled = true;
            $('catParent').disabled = true;
            $('addCatBtn').disabled = true;
            $('tagName').disabled = true;
            $('addTagBtn').disabled = true;
        }
    }

    async function addCategory() {
        const name = $('catName').value.trim();
        const parentId = $('catParent').value;
        if (!name) {
            PM.toast('请输入分类名称', 'err');
            return;
        }
        try {
            await PM.request('/api/categories', {
                method: 'POST',
                body: { name: name, parentId: parentId ? Number(parentId) : null }
            });
            $('catName').value = '';
            PM.toast('分类新增成功', 'ok');
            await loadTaxonomy();
        } catch (e) {
            PM.toast(e.message || '新增失败', 'err');
        }
    }

    async function addTag() {
        const name = $('tagName').value.trim();
        if (!name) {
            PM.toast('请输入标签名称', 'err');
            return;
        }
        try {
            await PM.request('/api/tags', { method: 'POST', body: { name: name } });
            $('tagName').value = '';
            PM.toast('标签新增成功', 'ok');
            await loadTaxonomy();
        } catch (e) {
            PM.toast(e.message || '新增失败', 'err');
        }
    }

    async function onCategoryAction(event) {
        const btn = event.target.closest('button[data-act]');
        if (!btn) {
            return;
        }
        const id = Number(btn.dataset.id);
        if (btn.dataset.act === 'delete') {
            const ok = await PM.confirm('删除分类后不可恢复；若分类下存在文档或子分类，系统将拒绝删除。是否继续？');
            if (!ok) {
                return;
            }
            try {
                await PM.request('/api/categories/' + id, { method: 'DELETE' });
                PM.toast('分类已删除', 'ok');
                await loadTaxonomy();
                await loadDocs();
            } catch (e) {
                PM.toast(e.message || '删除失败', 'err');
            }
            return;
        }
        const cat = state.categories.find((c) => c.catId === id);
        if (btn.dataset.act === 'move') {
            const options = state.categories.filter((c) => c.catId !== id)
                .map((c) => '<option value="' + c.catId + '">' + PM.esc(c.catName) + '</option>').join('');
            PM.openModal({
                title: '移动分类 · ' + (cat ? cat.catName : ''),
                body: '<div class="field"><label>新的父分类</label><select id="moveCatParent">' +
                    '<option value="">无（一级分类）</option>' + options + '</select></div>',
                okText: '保存',
                onOk: async (mask) => {
                    const parentValue = mask.querySelector('#moveCatParent').value;
                    await PM.request('/api/categories/' + id + '/move', {
                        method: 'PUT',
                        body: { parentId: parentValue ? Number(parentValue) : null }
                    });
                    PM.toast('分类已移动', 'ok');
                    await loadTaxonomy();
                    await loadDocs();
                }
            });
            return;
        }
        PM.openModal({
            title: '重命名分类',
            body: '<div class="field"><label>新的分类名称</label><input id="renameCat" value="' +
                PM.esc(cat ? cat.catName : '') + '"></div>',
            okText: '保存',
            onOk: async (mask) => {
                const name = mask.querySelector('#renameCat').value.trim();
                if (!name) {
                    throw { message: '分类名称不能为空' };
                }
                await PM.request('/api/categories/' + id, { method: 'PUT', body: { name: name } });
                PM.toast('分类已重命名', 'ok');
                await loadTaxonomy();
                await loadDocs();
            }
        });
    }

    async function onTagAction(event) {
        const btn = event.target.closest('button[data-act]');
        if (!btn) {
            return;
        }
        const id = Number(btn.dataset.id);
        const tag = state.tags.find((t) => t.tagId === id);
        if (btn.dataset.act === 'rename') {
            PM.openModal({
                title: '重命名标签',
                body: '<div class="field"><label>新的标签名称（最多 20 字）</label><input id="renameTag" maxlength="20" value="' +
                    PM.esc(tag ? tag.tagName : '') + '"></div>',
                okText: '保存',
                onOk: async (mask) => {
                    const name = mask.querySelector('#renameTag').value.trim();
                    if (!name) {
                        throw { message: '标签名称不能为空' };
                    }
                    await PM.request('/api/tags/' + id, { method: 'PUT', body: { name: name } });
                    PM.toast('标签已重命名', 'ok');
                    await loadTaxonomy();
                    await loadDocs();
                }
            });
            return;
        }
        if (btn.dataset.act === 'merge') {
            const options = state.tags.filter((t) => t.tagId !== id)
                .map((t) => '<option value="' + t.tagId + '">' + PM.esc(t.tagName) + '</option>').join('');
            if (!options) {
                PM.toast('至少需要两个标签才能合并', 'err');
                return;
            }
            PM.openModal({
                title: '合并标签 · ' + (tag ? tag.tagName : ''),
                body: '<div class="field"><label>合并到目标标签（源标签会被删除，文档关联自动转移）</label>' +
                    '<select id="mergeTagTarget">' + options + '</select></div>',
                okText: '确认合并',
                onOk: async (mask) => {
                    const targetId = Number(mask.querySelector('#mergeTagTarget').value);
                    await PM.request('/api/tags/merge', {
                        method: 'POST', body: { sourceId: id, targetId: targetId }
                    });
                    PM.toast('标签已合并', 'ok');
                    await loadTaxonomy();
                    await loadDocs();
                }
            });
            return;
        }
        if (btn.dataset.act !== 'delete') {
            return;
        }
        const ok = await PM.confirm('删除标签会同步解除其与文档的关联，文档本身不受影响。是否继续？');
        if (!ok) {
            return;
        }
        try {
            await PM.request('/api/tags/' + id, { method: 'DELETE' });
            PM.toast('标签已删除', 'ok');
            await loadTaxonomy();
            await loadDocs();
        } catch (e) {
            PM.toast(e.message || '删除失败', 'err');
        }
    }

    // ------------------------------------------------------------ 文档列表

    async function loadDocs() {
        const params = new URLSearchParams();
        params.set('page', state.page);
        params.set('size', state.size);
        const keyword = $('docKeyword').value.trim();
        if (keyword) {
            params.set('keyword', keyword);
        }
        if ($('docCategory').value) {
            params.set('categoryId', $('docCategory').value);
        }
        if ($('docTag').value) {
            params.set('tagId', $('docTag').value);
        }
        if ($('docUploader').value.trim()) {
            params.set('uploader', $('docUploader').value.trim());
        }
        params.set('sort', $('docSort').value);
        params.set('order', $('docSort').value === 'fileName' ? 'asc' : 'desc');
        if ($('docStatus').value) {
            params.set('status', $('docStatus').value);
        }
        if ($('includeArchived').checked) {
            params.set('includeArchived', 'true');
        }
        try {
            const data = await PM.request('/api/documents?' + params.toString());
            state.docs = data.list || [];
            renderDocs(data);
        } catch (e) {
            PM.toast(e.message || '加载文档失败', 'err');
        }
    }

    function renderDocs(data) {
        const tbody = $('docTbody');
        if (!state.docs.length) {
            tbody.innerHTML = '<tr><td colspan="11" class="empty">暂无文档，请上传 PDF 或调整筛选条件</td></tr>';
        } else {
            tbody.innerHTML = state.docs.map((doc) => {
                const tags = (doc.tags || []).map((t) => '<span class="tag">' + PM.esc(t.tagName) + '</span>').join('');
                const status = '<span class="status ' + PM.statusClass(doc.status) + '">' +
                    PM.statusText(doc.status) + '</span>';
                const checked = state.selectedDocs.has(doc.docId) ? ' checked' : '';
                return '<tr data-doc-id="' + doc.docId + '">' +
                    '<td><input type="checkbox" class="doc-check" data-id="' + doc.docId + '"' + checked + '></td>' +
                    '<td title="' + PM.esc(doc.fileName) + '">' + PM.esc(doc.fileName) + '</td>' +
                    '<td>' + PM.esc(doc.categoryName || '-') + '</td>' +
                    '<td>' + (tags || '-') + '</td>' +
                    '<td>' + PM.fmtSize(doc.fileSize) + '</td>' +
                    '<td>' + (doc.pageCount || 0) + '</td>' +
                    '<td>v' + (doc.versionCount || 1) + '</td>' +
                    '<td>' + PM.esc(doc.uploadUserName || '-') + '</td>' +
                    '<td>' + PM.fmtDate(doc.uploadTime) + '</td>' +
                    '<td>' + status + '</td>' +
                    '<td class="actions">' + actionsOf(doc) + '</td>' +
                    '</tr>';
            }).join('');
        }
        renderPager('docPager', data, (page) => {
            state.page = page;
            loadDocs();
        });
        updateBatchCount();
    }

    function onDocCheck(event) {
        if (!event.target.classList.contains('doc-check')) {
            return;
        }
        const id = Number(event.target.dataset.id);
        if (event.target.checked) {
            state.selectedDocs.add(id);
        } else {
            state.selectedDocs.delete(id);
        }
        updateBatchCount();
    }

    function togglePageSelection(checked) {
        state.docs.forEach((doc) => {
            if (checked) {
                state.selectedDocs.add(doc.docId);
            } else {
                state.selectedDocs.delete(doc.docId);
            }
        });
        document.querySelectorAll('.doc-check').forEach((box) => {
            box.checked = checked;
        });
        updateBatchCount();
    }

    function updateBatchCount() {
        const count = state.selectedDocs.size;
        if ($('batchCount')) {
            $('batchCount').textContent = '已选 ' + count + ' 项';
        }
        const boxes = document.querySelectorAll('.doc-check');
        const allChecked = boxes.length > 0 && Array.from(boxes).every((box) => box.checked);
        if ($('docCheckAll')) {
            $('docCheckAll').checked = allChecked;
        }
        if ($('docHeadCheck')) {
            $('docHeadCheck').checked = allChecked;
        }
    }

    function selectedIds() {
        return Array.from(state.selectedDocs);
    }

    async function batchDownload() {
        const docIds = selectedIds();
        if (!docIds.length) {
            PM.toast('请先勾选需要下载的文档', 'err');
            return;
        }
        try {
            const resp = await PM.request('/api/documents/batch-download', {
                method: 'POST', body: { docIds }, raw: true
            });
            const blob = await resp.blob();
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = 'documents.zip';
            a.click();
            setTimeout(() => URL.revokeObjectURL(url), 3000);
        } catch (e) {
            PM.toast(e.message || '批量下载失败', 'err');
        }
    }

    async function batchArchive(archived) {
        const docIds = selectedIds();
        if (!docIds.length) {
            PM.toast('请先勾选文档', 'err');
            return;
        }
        if (!confirm((archived ? '归档' : '解除归档') + '选中的 ' + docIds.length + ' 份文档？')) {
            return;
        }
        try {
            await PM.request('/api/documents/batch-archive', {
                method: 'POST', body: { docIds, archived }
            });
            PM.toast('批量操作完成');
            state.selectedDocs.clear();
            loadDocs();
        } catch (e) {
            PM.toast(e.message || '批量归档失败', 'err');
        }
    }

    async function batchCategory() {
        const docIds = selectedIds();
        if (!docIds.length) {
            PM.toast('请先勾选文档', 'err');
            return;
        }
        const options = state.categories.map((c) => c.catId + '=' + c.catName).join('，');
        const input = prompt('输入目标分类 ID（留空表示未分类）：\n' + options,
            $('docCategory').value || '');
        if (input === null) {
            return;
        }
        const categoryId = input.trim() ? Number(input.trim()) : null;
        try {
            await PM.request('/api/documents/batch-category', {
                method: 'PUT', body: { docIds, categoryId }
            });
            PM.toast('批量归类完成');
            state.selectedDocs.clear();
            loadDocs();
        } catch (e) {
            PM.toast(e.message || '批量归类失败', 'err');
        }
    }

    async function batchTag() {
        const docIds = selectedIds();
        if (!docIds.length) {
            PM.toast('请先勾选文档', 'err');
            return;
        }
        const options = state.tags.map((t) => t.tagId + '=' + t.tagName).join('，');
        const input = prompt('输入要追加的标签 ID，多个用逗号分隔：\n' + options, '');
        if (input === null || !input.trim()) {
            return;
        }
        const tagIds = input.split(',').map((v) => Number(v.trim())).filter((v) => v > 0);
        if (!tagIds.length) {
            PM.toast('标签 ID 不合法', 'err');
            return;
        }
        try {
            await PM.request('/api/documents/tags/batch', {
                method: 'POST', body: { docIds, tagIds }
            });
            PM.toast('批量打标完成');
            state.selectedDocs.clear();
            loadDocs();
        } catch (e) {
            PM.toast(e.message || '批量打标失败', 'err');
        }
    }

    function actionsOf(doc) {
        const id = doc.docId;
        const usable = doc.status === 1;
        let html = '';
        if (doc.status !== 5) {
            html += '<button class="btn btn-ghost btn-sm" data-act="read" data-id="' + id + '">阅读</button>';
        }
        if (usable) {
            html += '<button class="btn btn-ghost btn-sm" data-act="download" data-id="' + id + '"' +
                (PM.permissions.canDownload ? '' : ' disabled title="当前角色无下载权限"') + '>下载</button>' +
                '<button class="btn btn-ghost btn-sm" data-act="print" data-id="' + id + '"' +
                (PM.permissions.canPrint ? '' : ' disabled title="当前角色无打印权限"') + '>打印</button>';
        }
        if (PM.permissions.canEdit) {
            html += '<button class="btn btn-ghost btn-sm" data-act="versions" data-id="' + id + '">版本</button>' +
                '<button class="btn btn-ghost btn-sm" data-act="tags" data-id="' + id + '">打标</button>';
        }
        if (PM.isDocAdmin()) {
            if (doc.status === 1) {
                html += '<button class="btn btn-ghost btn-sm" data-act="archive" data-id="' + id + '">归档</button>';
            } else if (doc.status === 3) {
                html += '<button class="btn btn-ghost btn-sm" data-act="archive" data-id="' + id + '">解除归档</button>';
            } else {
                html += '<button class="btn btn-ghost btn-sm" disabled title="当前状态不可归档">归档</button>';
            }
            html += '<button class="btn btn-danger btn-sm" data-act="delete" data-id="' + id + '">删除</button>';
        }
        return html || '-';
    }

    function renderPager(id, data, onGo) {
        const el = $(id);
        if (!el) {
            return;
        }
        if (!data || !data.total) {
            el.innerHTML = '';
            return;
        }
        const page = data.page || 1;
        const size = data.size || 10;
        const totalPages = Math.max(1, Math.ceil(data.total / size));
        el.innerHTML = '<span>共 ' + data.total + ' 条，第 ' + page + ' / ' + totalPages + ' 页</span>' +
            '<button class="btn btn-ghost btn-sm" type="button" data-go="prev"' + (page <= 1 ? ' disabled' : '') + '>上一页</button>' +
            '<button class="btn btn-ghost btn-sm" type="button" data-go="next"' + (page >= totalPages ? ' disabled' : '') + '>下一页</button>';
        el.querySelector('[data-go="prev"]').onclick = () => { if (page > 1) { onGo(page - 1); } };
        el.querySelector('[data-go="next"]').onclick = () => { if (page < totalPages) { onGo(page + 1); } };
    }

    async function onDocAction(event) {
        const btn = event.target.closest('button[data-act]');
        if (!btn) {
            return;
        }
        const id = Number(btn.dataset.id);
        const doc = state.docs.find((d) => d.docId === id);
        if (!doc) {
            return;
        }
        const act = btn.dataset.act;
        if (act === 'read') {
            rememberListState();
            window.open('reader.html?docId=' + id, '_blank');
        } else if (act === 'download') {
            await downloadDoc(doc);
        } else if (act === 'print') {
            await printDoc(doc);
        } else if (act === 'versions') {
            openVersionModal(doc);
        } else if (act === 'tags') {
            openTagModal(doc);
        } else if (act === 'archive') {
            await archiveDoc(doc);
        } else if (act === 'delete') {
            await deleteDoc(doc);
        }
    }

    async function downloadDoc(doc) {
        try {
            const resp = await PM.request('/api/documents/' + doc.docId + '/download', { raw: true });
            const contentType = resp.headers.get('Content-Type') || '';
            if (contentType.indexOf('application/json') >= 0) {
                const json = await resp.json();
                throw { message: json.message || '下载失败' };
            }
            const blob = await resp.blob();
            const url = URL.createObjectURL(blob);
            const link = document.createElement('a');
            link.href = url;
            link.download = doc.fileName;
            document.body.appendChild(link);
            link.click();
            link.remove();
            setTimeout(() => URL.revokeObjectURL(url), 2000);
            PM.toast('已开始下载：' + doc.fileName, 'ok');
        } catch (e) {
            PM.toast(e.message || '下载失败', 'err');
        }
    }

    async function printDoc(doc) {
        PM.openModal({
            title: '打印预览 · ' + doc.fileName,
            body: '<div class="field"><label>页码范围（留空表示全部，共 ' + (doc.pageCount || 0) + ' 页）</label>' +
                '<input id="printRange" placeholder="如：1-3 或 1,3,5"></div>' +
                '<div class="field"><label>打印份数</label><input id="printCopies" type="number" min="1" max="99" value="1"></div>' +
                '<div style="font-size:12px;color:#6b7280;line-height:1.8">确认后将打开打印预览页，再调用系统打印对话框。</div>',
            okText: '打开打印预览',
            onOk: async (mask) => {
                const pageRange = mask.querySelector('#printRange').value.trim();
                const copies = Math.max(1, Math.min(99, Number(mask.querySelector('#printCopies').value) || 1));
                await PM.request('/api/documents/' + doc.docId + '/print', {
                    method: 'POST',
                    body: { pageRange: pageRange, copies: copies }
                });
                const url = 'reader.html?docId=' + doc.docId + '&print=1&pages=' +
                    encodeURIComponent(pageRange) + '&copies=' + copies;
                const win = window.open(url, '_blank');
                if (!win) {
                    PM.toast('浏览器拦截了打印窗口，请允许弹窗后重试', 'err');
                }
            }
        });
    }

    async function archiveDoc(doc) {
        const target = doc.status !== 3;
        const ok = await PM.confirm(target ? '归档后该文档将从常规列表隐藏，数据与文件完整保留。是否继续？'
            : '解除归档后文档回到可用状态并重新出现在常规列表。是否继续？');
        if (!ok) {
            return;
        }
        try {
            await PM.request('/api/documents/' + doc.docId + '/archive?archived=' + target, { method: 'PUT' });
            PM.toast(target ? '文档已归档' : '已解除归档', 'ok');
            await loadDocs();
        } catch (e) {
            PM.toast(e.message || '操作失败', 'err');
        }
    }

    async function deleteDoc(doc) {
        const ok = await PM.confirm('删除将移除文档记录、版本、书签、批注与 OCR 数据，文件不可恢复。是否确认删除《' + doc.fileName + '》？');
        if (!ok) {
            return;
        }
        try {
            await PM.request('/api/documents/' + doc.docId, { method: 'DELETE' });
            PM.toast('文档已删除', 'ok');
            await loadDocs();
        } catch (e) {
            PM.toast(e.message || '删除失败', 'err');
        }
    }

    // ------------------------------------------------------------ 上传

    function openUploadModal() {
        const catOptions = state.categories.map((c) =>
            '<option value="' + c.catId + '">' + PM.esc(c.catName) + '</option>').join('');
        const tagChecks = state.tags.map((t) =>
            '<label style="display:flex;align-items:center;gap:6px;font-size:13px">' +
            '<input type="checkbox" value="' + t.tagId + '" style="width:auto">' + PM.esc(t.tagName) + '</label>').join('');

        const modal = PM.openModal({
            title: '上传 PDF 文档',
            wide: true,
            footer: false,
            body:
                '<div class="upload-drop" id="dropZone">' +
                '<strong>点击选择或将 PDF 拖拽到此处</strong>' +
                '<span>支持批量上传，单文件不超过 200MB、单次最多 20 个；大文件自动分片并支持断点续传</span>' +
                '<input type="file" id="upFiles" accept=".pdf" multiple hidden></div>' +
                '<div class="upload-list" id="upList"><div class="upload-empty">尚未选择文件</div></div>' +
                '<div class="upload-fields">' +
                '<div class="field"><label for="upCat">所属分类</label><select id="upCat"><option value="">未分类</option>' +
                catOptions + '</select></div>' +
                '<div class="field"><label for="upRemark">备注说明</label><input id="upRemark" placeholder="如：2026 年度合同扫描件"></div>' +
                '<div class="field" style="flex-basis:100%"><label>标签（可多选）</label>' +
                '<div style="display:flex;gap:14px;flex-wrap:wrap">' +
                (tagChecks || '<span style="color:#6b7280;font-size:12px">暂无标签</span>') + '</div></div></div>' +
                '<div class="upload-summary" id="upSummary">等待选择文件</div>' +
                '<div class="modal-foot upload-foot">' +
                '<button class="btn btn-ghost" type="button" id="upClose">关闭</button>' +
                '<button class="btn btn-primary" type="button" id="upStart">开始上传</button></div>',
            onOpen: (mask) => {
                const items = [];
                const dropZone = mask.querySelector('#dropZone');
                const input = mask.querySelector('#upFiles');
                const list = mask.querySelector('#upList');
                const summary = mask.querySelector('#upSummary');
                const startBtn = mask.querySelector('#upStart');
                mask.querySelector('#upClose').onclick = () => modal.close();

                dropZone.onclick = () => input.click();
                dropZone.ondragover = (event) => {
                    event.preventDefault();
                    dropZone.classList.add('drag');
                };
                dropZone.ondragleave = () => dropZone.classList.remove('drag');
                dropZone.ondrop = (event) => {
                    event.preventDefault();
                    dropZone.classList.remove('drag');
                    addFiles(event.dataTransfer.files);
                };
                input.onchange = () => {
                    addFiles(input.files);
                    input.value = '';
                };

                function addFiles(files) {
                    const incoming = Array.from(files);
                    const remain = 20 - items.length;
                    if (remain <= 0) {
                        PM.toast('单次最多上传 20 个文件，请分批上传', 'err');
                        return;
                    }
                    if (incoming.length > remain) {
                        PM.toast('单次最多 20 个文件，已只保留前 ' + remain + ' 个', 'err');
                    }
                    incoming.slice(0, remain).forEach((file) => {
                        items.push({ file: file, status: 'pending', progress: 0, message: '等待上传' });
                    });
                    render();
                }

                function render() {
                    if (!items.length) {
                        list.innerHTML = '<div class="upload-empty">尚未选择文件</div>';
                        summary.textContent = '等待选择文件';
                        return;
                    }
                    list.innerHTML = items.map((item, index) => {
                        const pct = Math.max(0, Math.min(100, Math.round(item.progress)));
                        const cls = item.status === 'success' ? 'ok' : (item.status === 'fail' ? 'bad' : '');
                        return '<div class="upload-item ' + cls + '">' +
                            '<div class="upload-row"><span class="upload-name" title="' + PM.esc(item.file.name) + '">' +
                            PM.esc(item.file.name) + '</span><span class="upload-size">' + PM.fmtSize(item.file.size) + '</span>' +
                            '<span class="upload-status">' + PM.esc(item.message) + '</span>' +
                            (item.status === 'pending' || item.status === 'fail'
                                ? '<button class="btn btn-ghost btn-sm" data-remove="' + index + '">移除</button>' : '') +
                            (item.status === 'fail'
                                ? '<button class="btn btn-ghost btn-sm" data-retry="' + index + '">重试</button>' : '') +
                            '</div><div class="progress"><span style="width:' + pct + '%"></span></div></div>';
                    }).join('');
                    list.querySelectorAll('[data-remove]').forEach((btn) => {
                        btn.onclick = () => {
                            items.splice(Number(btn.dataset.remove), 1);
                            render();
                        };
                    });
                    list.querySelectorAll('[data-retry]').forEach((btn) => {
                        btn.onclick = async () => {
                            const item = items[Number(btn.dataset.retry)];
                            item.status = 'pending';
                            item.message = '等待重试';
                            render();
                            await runOne(item);
                        };
                    });
                    const done = items.filter((i) => i.status === 'success').length;
                    const failed = items.filter((i) => i.status === 'fail').length;
                    const pending = items.length - done - failed;
                    summary.textContent = '共 ' + items.length + ' 个文件：成功 ' + done + '，失败 ' + failed + '，待上传 ' + pending;
                }

                async function runOne(item) {
                    const categoryId = mask.querySelector('#upCat').value;
                    const remark = mask.querySelector('#upRemark').value.trim();
                    const tagIds = [];
                    mask.querySelectorAll('input[type="checkbox"]:checked').forEach((cb) => tagIds.push(Number(cb.value)));

                    const file = item.file;
                    if (!/\.pdf$/i.test(file.name)) {
                        item.status = 'fail';
                        item.message = '仅支持 PDF 格式';
                        render();
                        return;
                    }
                    if (file.size > 200 * 1024 * 1024) {
                        item.status = 'fail';
                        item.message = '超过 200MB 上限';
                        render();
                        return;
                    }
                    item.status = 'uploading';
                    item.progress = 0;
                    item.message = '上传中…';
                    render();
                    try {
                        let result;
                        if (file.size > 4 * 1024 * 1024) {
                            result = await uploadChunked(file, item, categoryId, remark, tagIds, render);
                        } else {
                            const form = new FormData();
                            form.append('files', file);
                            if (categoryId) {
                                form.append('categoryId', categoryId);
                            }
                            tagIds.forEach((id) => form.append('tagIds', id));
                            if (remark) {
                                form.append('remark', remark);
                            }
                            const rows = await xhrJson('POST', '/api/documents', form, (pct) => {
                                item.progress = pct * 0.95;
                                item.message = '上传中 ' + Math.round(pct) + '%';
                                render();
                            });
                            result = rows && rows[0] ? rows[0] : null;
                        }
                        if (!result || !result.success) {
                            item.status = 'fail';
                            item.message = (result && result.message) || '上传失败';
                        } else {
                            item.status = 'success';
                            item.progress = 100;
                            item.message = result.message || ('已入库 docId=' + result.docId);
                        }
                    } catch (e) {
                        item.status = 'fail';
                        item.message = e.message || '上传失败';
                    }
                    render();
                    await loadDocs();
                    loadStats();
                }

                startBtn.onclick = async () => {
                    const pending = items.filter((i) => i.status === 'pending' || i.status === 'fail');
                    if (!pending.length) {
                        PM.toast('请先选择待上传的 PDF', 'err');
                        return;
                    }
                    startBtn.disabled = true;
                    startBtn.textContent = '上传中…';
                    try {
                        for (const item of pending) {
                            if (item.status === 'fail') {
                                item.status = 'pending';
                            }
                            await runOne(item);
                        }
                    } finally {
                        startBtn.disabled = false;
                        startBtn.textContent = '继续上传';
                    }
                    const failed = items.filter((i) => i.status === 'fail').length;
                    PM.toast(failed ? ('上传完成，失败 ' + failed + ' 个可重试') : '全部文件上传成功',
                        failed ? 'err' : 'ok');
                    await loadTaxonomy();
                };
                render();
            }
        });
    }

    /** 大文件分片上传：初始化返回已传分片，跳过它们即实现断点续传。 */
    async function uploadChunked(file, item, categoryId, remark, tagIds, render) {
        if (!item.hash) {
            const digest = await crypto.subtle.digest('SHA-256', await file.arrayBuffer());
            item.hash = Array.from(new Uint8Array(digest)).map((b) => b.toString(16).padStart(2, '0')).join('').substring(0, 32);
        }
        const init = await PM.request('/api/documents/chunks', {
            method: 'POST',
            body: { fileName: file.name, fileSize: file.size, hash: item.hash }
        });
        const uploaded = init.uploaded || [];
        const total = init.totalChunks;
        const chunkSize = init.chunkSize;
        let sentBytes = uploaded.length * chunkSize;
        for (let index = 0; index < total; index++) {
            if (uploaded.indexOf(index) >= 0) {
                continue;
            }
            const start = index * chunkSize;
            const end = Math.min(file.size, start + chunkSize);
            const blob = file.slice(start, end);
            const form = new FormData();
            form.append('chunk', blob, file.name + '.part' + index);
            await xhrJson('POST', '/api/documents/chunks/' + init.uploadId + '/' + index, form, (pct) => {
                item.progress = Math.min(99, ((sentBytes + blob.size * pct / 100) / file.size) * 100);
                item.message = '分片 ' + (index + 1) + '/' + total + ' · ' + Math.round(item.progress) + '%';
                render();
            });
            sentBytes += blob.size;
            item.progress = Math.min(99, (sentBytes / file.size) * 100);
            item.message = '已上传 ' + (index + 1) + '/' + total + ' 片';
            render();
        }
        const result = await PM.request('/api/documents/chunks/' + init.uploadId + '/complete', {
            method: 'POST',
            body: {
                fileName: file.name,
                fileSize: file.size,
                categoryId: categoryId ? Number(categoryId) : null,
                tagIds: tagIds,
                remark: remark
            }
        });
        return result;
    }

    function xhrJson(method, url, body, onProgress) {
        return new Promise((resolve, reject) => {
            const xhr = new XMLHttpRequest();
            xhr.open(method, url);
            if (PM.token) {
                xhr.setRequestHeader('Authorization', 'Bearer ' + PM.token);
            }
            xhr.upload.onprogress = (event) => {
                if (event.lengthComputable && onProgress) {
                    onProgress(event.loaded / event.total * 100);
                }
            };
            xhr.onload = () => {
                let json = null;
                try {
                    json = JSON.parse(xhr.responseText);
                } catch (e) {
                    reject({ message: '服务器返回异常（' + xhr.status + '）' });
                    return;
                }
                if (xhr.status === 401) {
                    PM.clearSession();
                    location.href = 'index.html';
                    reject({ message: '登录已过期' });
                    return;
                }
                if (json.code === 0) {
                    resolve(json.data);
                } else {
                    reject({ code: json.code, message: json.message || '上传失败' });
                }
            };
            xhr.onerror = () => reject({ message: '网络中断，可重试续传' });
            xhr.send(body);
        });
    }

    // ------------------------------------------------------------ 版本管理

    async function openVersionModal(doc) {
        let versions;
        try {
            versions = await PM.request('/api/versions/' + doc.docId);
        } catch (e) {
            PM.toast(e.message || '版本加载失败', 'err');
            return;
        }
        const rows = versions.map((v) => {
            const isCurrent = !!v.current;
            return '<tr' + (isCurrent ? ' class="version-row-current"' : '') + '>' +
                '<td>v' + v.versionNo + (isCurrent ? ' <span class="version-current-badge">当前</span>' : '') + '</td>' +
                '<td>' + PM.fmtDate(v.changeTime) + '</td>' +
                '<td>' + PM.esc(v.changeUserName) + '</td><td>' + PM.esc(v.changeNote || '-') + '</td>' +
                '<td class="actions"><button class="btn btn-ghost btn-sm" data-preview="' + v.versionId + '">预览</button>' +
                (isCurrent
                    ? '<span class="version-current-text">当前版本</span>'
                    : '<button class="btn btn-ghost btn-sm" data-rb="' + v.versionId + '">回溯到此版本</button>') +
                '</td></tr>';
        }).join('') || '<tr><td colspan="5" class="empty">暂无版本记录</td></tr>';

        let modal = null;
        modal = PM.openModal({
            title: '版本管理 · ' + doc.fileName,
            wide: true,
            width: 'min(1120px, 96vw)',
            body: '<div class="field"><label>历史版本（不可删除，回溯会生成新版本记录并保留全部历史）</label>' +
                '<table class="data"><thead><tr><th>版本</th><th>时间</th><th>变更人</th><th>变更说明</th><th>操作</th></tr></thead>' +
                '<tbody>' + rows + '</tbody></table></div>' +
                '<div class="field"><label>上传新版本 PDF</label><input type="file" id="verFile" accept=".pdf"></div>' +
                '<div class="field"><label>变更说明</label><input id="verNote" placeholder="如：修订第三章条款"></div>',
            okText: '上传新版本',
            onOpen: (mask) => {
                mask.querySelectorAll('[data-preview]').forEach((btn) => {
                    btn.onclick = () => {
                        const version = versions.find((v) => String(v.versionId) === String(btn.dataset.preview));
                        previewVersion(doc, version);
                    };
                });
                mask.querySelectorAll('[data-rb]').forEach((btn) => {
                    btn.onclick = async () => {
                        const ok = await PM.confirm('回溯将生成一条新版本记录，原有历史版本全部保留。是否继续？');
                        if (!ok) {
                            return;
                        }
                        try {
                            await PM.request('/api/versions/rollback', {
                                method: 'POST',
                                body: { docId: doc.docId, versionId: Number(btn.dataset.rb) }
                            });
                            PM.toast('版本回溯成功', 'ok');
                            modal.close();
                            await loadDocs();
                        } catch (e) {
                            PM.toast(e.message || '回溯失败', 'err');
                        }
                    };
                });
            },
            onOk: async (mask) => {
                const input = mask.querySelector('#verFile');
                if (!input.files.length) {
                    throw { message: '请选择新版本 PDF 文件' };
                }
                const note = mask.querySelector('#verNote').value.trim();
                if (!note) {
                    throw { message: '请填写版本变更说明' };
                }
                const formData = new FormData();
                formData.append('docId', doc.docId);
                formData.append('file', input.files[0]);
                formData.append('note', note);
                await PM.request('/api/versions/upload', { method: 'POST', body: formData });
                PM.toast('新版本上传成功', 'ok');
                await loadDocs();
            }
        });
    }


    async function previewVersion(doc, version) {
        if (!version) {
            PM.toast('版本记录不存在', 'err');
            return;
        }
        let objectUrl = '';
        try {
            const resp = await PM.request('/api/versions/' + version.versionId + '/file', { raw: true });
            const contentType = resp.headers.get('Content-Type') || '';
            if (contentType.indexOf('application/json') >= 0) {
                const json = await resp.json();
                throw { message: json.message || '历史版本加载失败' };
            }
            const buffer = await resp.arrayBuffer();
            objectUrl = URL.createObjectURL(new Blob([buffer], { type: 'application/pdf' }));
        } catch (e) {
            PM.toast(e.message || '历史版本加载失败', 'err');
            return;
        }

        PM.openModal({
            title: '历史版本预览 · v' + version.versionNo + ' · ' + doc.fileName,
            wide: true,
            width: 'min(1100px, 94vw)',
            height: '86vh',
            footer: false,
            bodyClass: 'version-preview-body',
            body: '<div class="version-preview-meta">' +
                '<span>版本 <b>v' + version.versionNo + '</b></span>' +
                '<span>' + PM.esc(PM.fmtDate(version.changeTime)) + '</span>' +
                '<span>变更人：' + PM.esc(version.changeUserName || '未知') + '</span>' +
                '<span class="ver-note" title="' + PM.esc(version.changeNote || '-') + '">变更说明：' +
                PM.esc(version.changeNote || '-') + '</span>' +
                '<a class="btn btn-ghost btn-sm" href="' + objectUrl + '" target="_blank" rel="noopener">新窗口打开</a>' +
                '<a class="btn btn-ghost btn-sm" href="' + objectUrl + '" download="' + PM.esc(doc.fileName.replace(/\.pdf$/i, '') +
                '-v' + version.versionNo + '.pdf') + '">下载此版本</a>' +
                '</div>' +
                '<iframe class="version-preview-frame" title="历史版本 PDF 预览" src="' + objectUrl + '"></iframe>',
            onClose: () => {
                if (objectUrl) {
                    setTimeout(() => URL.revokeObjectURL(objectUrl), 30000);
                }
            }
        });
    }

    function openTagModal(doc) {
        const selected = new Set((doc.tags || []).map((t) => t.tagId));
        const checks = state.tags.map((t) =>
            '<label style="display:flex;align-items:center;gap:6px;font-size:13px">' +
            '<input type="checkbox" value="' + t.tagId + '" style="width:auto"' +
            (selected.has(t.tagId) ? ' checked' : '') + '>' + PM.esc(t.tagName) + '</label>').join('');
        PM.openModal({
            title: '文档打标 · ' + doc.fileName,
            body: '<div class="field"><label>选择标签（可多选）</label><div style="display:flex;gap:14px;flex-wrap:wrap">' +
                (checks || '<span style="color:#6b7280">暂无标签，请先在分类与标签页新增</span>') + '</div></div>',
            okText: '保存标签',
            onOk: async (mask) => {
                const ids = [];
                mask.querySelectorAll('input[type="checkbox"]:checked').forEach((cb) => ids.push(Number(cb.value)));
                await PM.request('/api/documents/' + doc.docId + '/tags', {
                    method: 'POST',
                    body: { tagIds: ids }
                });
                PM.toast('标签已保存', 'ok');
                await loadDocs();
            }
        });
    }

    // ------------------------------------------------------------ 权限矩阵

    async function loadPermissions() {
        if (!PM.isAdmin()) {
            return;
        }
        try {
            const list = await PM.request('/api/permissions');
            $('permTbody').innerHTML = list.map((p) =>
                '<tr><td>' + PM.esc(PM.roleText(p.role)) + '（' + PM.esc(p.role) + '）</td>' +
                '<td><input type="checkbox" data-role="' + p.role + '" data-field="canDownload"' + (p.canDownload ? ' checked' : '') + '></td>' +
                '<td><input type="checkbox" data-role="' + p.role + '" data-field="canPrint"' + (p.canPrint ? ' checked' : '') + '></td>' +
                '<td><input type="checkbox" data-role="' + p.role + '" data-field="canEdit"' + (p.canEdit ? ' checked' : '') + '></td>' +
                '<td><button class="btn btn-primary btn-sm" data-save="' + p.role + '">保存</button></td></tr>'
            ).join('');
            $('permTbody').querySelectorAll('[data-save]').forEach((btn) => {
                btn.onclick = () => savePermission(btn.dataset.save);
            });
        } catch (e) {
            PM.toast(e.message || '权限加载失败', 'err');
        }
    }

    async function savePermission(role) {
        const read = (field) => {
            const el = $('permTbody').querySelector('[data-role="' + role + '"][data-field="' + field + '"]');
            return el ? el.checked : false;
        };
        try {
            await PM.request('/api/permissions', {
                method: 'PUT',
                body: {
                    role: role,
                    canDownload: read('canDownload'),
                    canPrint: read('canPrint'),
                    canEdit: read('canEdit')
                }
            });
            PM.toast('权限已保存（' + PM.roleText(role) + '），重新登录后前端按钮同步', 'ok');
        } catch (e) {
            PM.toast(e.message || '保存失败', 'err');
        }
    }

    // ------------------------------------------------------------ 操作日志

    async function loadLogs(page) {
        if (!PM.isAdmin()) {
            return;
        }
        state.logPage = page;
        const params = new URLSearchParams({ page: page, size: 20 });
        const action = $('logAction').value;
        if (action) {
            params.set('action', action);
        }
        if ($('logStart') && $('logStart').value) {
            params.set('startTime', $('logStart').value);
        }
        if ($('logEnd') && $('logEnd').value) {
            params.set('endTime', $('logEnd').value);
        }
        try {
            const data = await PM.request('/api/logs?' + params.toString());
            const rows = (data.list || []).map((log) =>
                '<tr><td>' + PM.fmtDate(log.time) + '</td><td>' + PM.esc(log.userName) + '</td>' +
                '<td>' + PM.esc(log.action) + '</td><td>' + PM.esc(log.detail || '-') + '</td>' +
                '<td>' + PM.esc(log.ip) + '</td></tr>'
            ).join('') || '<tr><td colspan="5" class="empty">暂无日志</td></tr>';
            $('logTbody').innerHTML = rows;
            renderPager('logPager', data, (p) => loadLogs(p));
        } catch (e) {
            PM.toast(e.message || '日志加载失败', 'err');
        }
    }

    async function changePassword() {
        PM.openModal({
            title: '修改登录口令',
            body: '<div class="field"><label>原口令</label><input id="cpOld" type="password"></div>' +
                '<div class="field"><label>新口令</label><input id="cpNew" type="password" placeholder="8-32 位，含字母与数字"></div>' +
                '<div class="field"><label>确认新口令</label><input id="cpConfirm" type="password"></div>',
            okText: '修改口令',
            onOk: async (mask) => {
                await PM.request('/api/auth/password', {
                    method: 'PUT',
                    body: {
                        oldPassword: mask.querySelector('#cpOld').value,
                        newPassword: mask.querySelector('#cpNew').value,
                        confirmPassword: mask.querySelector('#cpConfirm').value
                    }
                });
                PM.toast('口令已修改，请重新登录', 'ok');
                setTimeout(() => {
                    PM.clearSession();
                    location.href = 'index.html';
                }, 1200);
            }
        });
    }

    async function exportLogs() {
        const params = new URLSearchParams();
        if ($('logAction').value) {
            params.set('action', $('logAction').value);
        }
        if ($('logStart').value) {
            params.set('startTime', $('logStart').value);
        }
        if ($('logEnd').value) {
            params.set('endTime', $('logEnd').value);
        }
        try {
            const resp = await PM.request('/api/logs/export?' + params.toString(), { raw: true });
            const blob = await resp.blob();
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = 'operation-logs.csv';
            a.click();
            setTimeout(() => URL.revokeObjectURL(url), 3000);
        } catch (e) {
            PM.toast(e.message || '日志导出失败', 'err');
        }
    }

    // ------------------------------------------------------------ 统计 / 个人资料 / 用户管理 / 我的日志

    async function loadStats() {
        try {
            const data = await PM.request('/api/stats');
            $('statDocs').textContent = data.docCount + ' 份';
            $('statStorage').textContent = PM.fmtSize(data.storageBytes);
            $('statWeek').textContent = data.weeklyUploads + ' 份';
            $('statOcr').textContent = data.ocrDocs + ' 份';
            $('statArchive').textContent = (data.archivedCount || 0) + ' 份';
        } catch (e) {
            // 统计失败不影响主流程
        }
    }

    function fillProfile() {
        $('pfUserName').value = PM.user.userName || '';
        $('pfRole').value = PM.roleText(PM.user.role);
        $('pfRealName').value = PM.user.realName || '';
        $('pfEmail').value = PM.user.email || '';
        $('pfPhone').value = PM.user.phone || '';
    }

    async function saveProfile() {
        try {
            await PM.request('/api/auth/profile', {
                method: 'PUT',
                body: {
                    realName: $('pfRealName').value.trim(),
                    email: $('pfEmail').value.trim(),
                    phone: $('pfPhone').value.trim()
                }
            });
            await PM.refresh();
            renderUser();
            PM.toast('个人资料已保存', 'ok');
        } catch (e) {
            PM.toast(e.message || '保存失败', 'err');
        }
    }

    async function loadUsers(page) {
        if (!PM.isAdmin()) {
            return;
        }
        const params = new URLSearchParams({ page: page, size: 10 });
        if ($('userKeyword').value.trim()) {
            params.set('keyword', $('userKeyword').value.trim());
        }
        if ($('userRoleFilter').value) {
            params.set('role', $('userRoleFilter').value);
        }
        try {
            const data = await PM.request('/api/users?' + params.toString());
            const rows = (data.list || []).map((user) =>
                '<tr><td>' + PM.esc(user.userName) + '</td>' +
                '<td>' + PM.esc(user.realName || '-') + '</td>' +
                '<td>' + PM.esc(PM.roleText(user.role)) + '</td>' +
                '<td>' + PM.esc([user.phone, user.email].filter(Boolean).join(' / ') || '-') + '</td>' +
                '<td>' + (user.status === 1 ? '<span class="status s1">启用</span>' : '<span class="status s3">停用</span>') + '</td>' +
                '<td>' + PM.fmtDate(user.createTime) + '</td>' +
                '<td class="actions">' +
                '<button class="btn btn-ghost btn-sm" data-user="' + user.userId + '" data-act="status" data-status="' + (user.status === 1 ? 0 : 1) + '">' +
                (user.status === 1 ? '停用' : '启用') + '</button>' +
                '<button class="btn btn-ghost btn-sm" data-user="' + user.userId + '" data-act="pwd">重置密码</button>' +
                '<button class="btn btn-ghost btn-sm" data-user="' + user.userId + '" data-act="role">改角色</button>' +
                '<button class="btn btn-danger btn-sm" data-user="' + user.userId + '" data-act="delete">删除</button>' +
                '</td></tr>'
            ).join('') || '<tr><td colspan="7" class="empty">暂无用户</td></tr>';
            $('userTbody').innerHTML = rows;
            renderPager('userPager', data, (p) => loadUsers(p));
        } catch (e) {
            PM.toast(e.message || '用户列表加载失败', 'err');
        }
    }

    function openAddUser() {
        PM.openModal({
            title: '新增用户账号',
            body: '<div class="field"><label>登录账号</label><input id="nuName" placeholder="4-20 位字母/数字/下划线"></div>' +
                '<div class="field"><label>初始密码</label><input id="nuPwd" type="password" placeholder="8-32 位，含字母与数字"></div>' +
                '<div class="field"><label>真实姓名</label><input id="nuReal"></div>' +
                '<div class="field"><label>角色</label><select id="nuRole">' +
                '<option value="GeneralUser">普通用户</option><option value="DocAdmin">文档管理员</option>' +
                '<option value="Admin">系统管理员</option></select></div>' +
                '<div class="field"><label>联系电话</label><input id="nuPhone"></div>' +
                '<div class="field"><label>电子邮箱</label><input id="nuEmail" type="email"></div>',
            okText: '创建账号',
            onOk: async (mask) => {
                await PM.request('/api/users', {
                    method: 'POST',
                    body: {
                        userName: mask.querySelector('#nuName').value.trim(),
                        password: mask.querySelector('#nuPwd').value,
                        realName: mask.querySelector('#nuReal').value.trim(),
                        role: mask.querySelector('#nuRole').value,
                        phone: mask.querySelector('#nuPhone').value.trim(),
                        email: mask.querySelector('#nuEmail').value.trim()
                    }
                });
                PM.toast('账号已创建', 'ok');
                await loadUsers(1);
                loadStats();
            }
        });
    }

    async function onUserAction(event) {
        const btn = event.target.closest('button[data-user]');
        if (!btn) {
            return;
        }
        const userId = Number(btn.dataset.user);
        if (btn.dataset.act === 'status') {
            const target = Number(btn.dataset.status);
            const ok = await PM.confirm(target === 1 ? '确认启用该账号？' : '停用后该账号的所有会话立即失效，是否继续？');
            if (!ok) {
                return;
            }
            try {
                await PM.request('/api/users/' + userId + '/status', { method: 'PUT', body: { status: target } });
                PM.toast(target === 1 ? '账号已启用' : '账号已停用', 'ok');
                await loadUsers(1);
            } catch (e) {
                PM.toast(e.message || '操作失败', 'err');
            }
            return;
        }
        if (btn.dataset.act === 'role') {
            PM.openModal({
                title: '修改用户角色',
                body: '<div class="field"><label>新角色</label><select id="urRole">' +
                    '<option value="GeneralUser">普通用户</option>' +
                    '<option value="DocAdmin">文档管理员</option>' +
                    '<option value="Admin">系统管理员</option></select></div>' +
                    '<div style="font-size:12px;color:#6b7280">修改后该账号现有会话立即失效，需要重新登录。</div>',
                okText: '保存',
                onOk: async (mask) => {
                    await PM.request('/api/users/' + userId + '/role', {
                        method: 'PUT', body: { role: mask.querySelector('#urRole').value }
                    });
                    PM.toast('角色已修改', 'ok');
                    await loadUsers(1);
                }
            });
            return;
        }
        if (btn.dataset.act === 'delete') {
            const ok = await PM.confirm('删除后不可恢复；已上传文档的账号会被系统拒绝删除。是否继续？');
            if (!ok) {
                return;
            }
            try {
                await PM.request('/api/users/' + userId, { method: 'DELETE' });
                PM.toast('账号已删除', 'ok');
                await loadUsers(1);
                loadStats();
            } catch (e) {
                PM.toast(e.message || '删除失败', 'err');
            }
            return;
        }
        if (btn.dataset.act === 'pwd') {
            PM.openModal({
                title: '重置用户密码',
                body: '<div class="field"><label>新密码</label><input id="rpPwd" type="password" placeholder="8-32 位，含字母与数字"></div>' +
                    '<div style="font-size:12px;color:#6b7280">重置后该账号的现有会话将立即失效。</div>',
                okText: '确认重置',
                onOk: async (mask) => {
                    await PM.request('/api/users/' + userId + '/password', {
                        method: 'PUT',
                        body: { password: mask.querySelector('#rpPwd').value }
                    });
                    PM.toast('密码已重置', 'ok');
                }
            });
        }
    }

    async function loadArchive(page) {
        const params = new URLSearchParams({ page: page, size: 10, status: 3, includeArchived: 'true', sort: 'archiveTime', order: 'desc' });
        try {
            const data = await PM.request('/api/documents?' + params.toString());
            const docs = data.list || [];
            $('archiveCount').textContent = '共 ' + (data.total || 0) + ' 份归档文档';
            $('archiveTbody').innerHTML = docs.map((doc) =>
                '<tr data-archive-id="' + doc.docId + '">' +
                '<td><input type="checkbox" class="archive-check" data-id="' + doc.docId + '"></td>' +
                '<td>' + PM.esc(doc.fileName) + '</td>' +
                '<td>' + PM.esc(doc.categoryName || '-') + '</td>' +
                '<td>' + PM.fmtSize(doc.fileSize) + '</td>' +
                '<td>' + PM.esc(doc.archivedByName || '-') + '</td>' +
                '<td>' + PM.fmtDate(doc.archivedAt) + '</td>' +
                '<td><button class="btn btn-ghost btn-sm" data-archive-read="' + doc.docId + '">阅读</button> ' +
                '<button class="btn btn-ghost btn-sm" data-unarchive="' + doc.docId + '">解除归档</button></td>' +
                '</tr>'
            ).join('') || '<tr><td colspan="7" class="empty">暂无归档文档</td></tr>';
            $('archiveTbody').querySelectorAll('[data-unarchive]').forEach((btn) => {
                btn.onclick = () => unarchiveOne(Number(btn.dataset.unarchive));
            });
            $('archiveTbody').querySelectorAll('[data-archive-read]').forEach((btn) => {
                btn.onclick = () => {
                    window.open('reader.html?docId=' + btn.dataset.archiveRead, '_blank');
                };
            });
            renderPager('archivePager', data, (p) => loadArchive(p));
        } catch (e) {
            PM.toast(e.message || '归档列表加载失败', 'err');
        }
    }

    async function unarchiveOne(docId) {
        const ok = await PM.confirm('确认将该文档解除归档并恢复到文档列表？');
        if (!ok) {
            return;
        }
        try {
            await PM.request('/api/documents/' + docId + '/archive?archived=false', {
                method: 'PUT'
            });
            PM.toast('已解除归档', 'ok');
            loadArchive(1);
            loadDocs();
        } catch (e) {
            PM.toast(e.message || '解除归档失败', 'err');
        }
    }

    async function batchUnarchive() {
        const ids = Array.from($('archiveTbody').querySelectorAll('.archive-check:checked'))
            .map((box) => Number(box.dataset.id));
        if (!ids.length) {
            PM.toast('请先勾选归档文档', 'err');
            return;
        }
        try {
            await PM.request('/api/documents/batch-archive', {
                method: 'POST', body: { docIds: ids, archived: false }
            });
            PM.toast('批量解除归档完成', 'ok');
            loadArchive(1);
            loadDocs();
        } catch (e) {
            PM.toast(e.message || '批量解除归档失败', 'err');
        }
    }

    async function loadMyLogs(page) {
        state.myLogPage = page || 1;
        const params = new URLSearchParams({ page: state.myLogPage, size: 20 });
        if ($('myLogAction').value) {
            params.set('action', $('myLogAction').value);
        }
        try {
            const data = await PM.request('/api/logs/mine?' + params.toString());
            $('myLogTbody').innerHTML = (data.list || []).map((log) =>
                '<tr><td>' + PM.fmtDate(log.time) + '</td><td>' + PM.esc(log.action) + '</td>' +
                '<td>' + PM.esc(log.detail || '-') + '</td><td>' + PM.esc(log.ip || '-') + '</td></tr>'
            ).join('') || '<tr><td colspan="4" class="empty">暂无操作记录</td></tr>';
            renderPager('myLogPager', data, (p) => loadMyLogs(p));
        } catch (e) {
            PM.toast(e.message || '个人日志加载失败', 'err');
        }
    }

    // 暴露给 search.js 复用
    window.APP = {
        state: state,
        loadDocs: loadDocs,
        renderPager: renderPager,
        actionsOf: actionsOf,
        downloadDoc: downloadDoc,
        printDoc: printDoc
    };
})();
