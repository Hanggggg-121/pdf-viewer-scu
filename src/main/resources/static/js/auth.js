(function () {
    'use strict';

    if (PM.token && PM.user) {
        PM.refresh()
            .then(() => { location.href = 'home.html?v=20261126b'; })
            .catch(() => { PM.clearSession(); });
    }

    const tabs = document.querySelectorAll('.tabs button');
    const loginForm = document.getElementById('loginForm');
    const registerForm = document.getElementById('registerForm');

    tabs.forEach((tab) => {
        tab.addEventListener('click', () => {
            tabs.forEach((t) => t.classList.remove('active'));
            tab.classList.add('active');
            const isLogin = tab.dataset.tab === 'login';
            loginForm.classList.toggle('hidden', !isLogin);
            registerForm.classList.toggle('hidden', isLogin);
        });
    });

    loginForm.addEventListener('submit', async (event) => {
        event.preventDefault();
        const userName = document.getElementById('loginName').value.trim();
        const password = document.getElementById('loginPwd').value;
        const remember = document.getElementById('remember').checked;
        if (!userName || !password) {
            PM.toast('请输入账号与密码', 'err');
            return;
        }
        try {
            const data = await PM.request('/api/auth/login', {
                method: 'POST',
                body: { userName: userName, password: password, remember: remember }
            });
            PM.setSession(data.token, data.user, data.permissions);
            PM.toast('登录成功，正在进入系统…', 'ok');
            setTimeout(() => { location.href = 'home.html?v=20261126b'; }, 420);
        } catch (e) {
            PM.toast(e.message || '登录失败', 'err');
        }
    });

    registerForm.addEventListener('submit', async (event) => {
        event.preventDefault();
        const payload = {
            userName: document.getElementById('regName').value.trim(),
            password: document.getElementById('regPwd').value,
            confirmPassword: document.getElementById('regPwd2').value,
            realName: document.getElementById('regReal').value.trim(),
            phone: document.getElementById('regPhone').value.trim()
        };
        if (!payload.userName || !payload.password) {
            PM.toast('请填写账号与密码', 'err');
            return;
        }
        try {
            await PM.request('/api/auth/register', { method: 'POST', body: payload });
            PM.toast('注册成功，请使用新账号登录', 'ok');
            document.getElementById('loginName').value = payload.userName;
            document.getElementById('loginPwd').value = '';
            tabs[0].click();
        } catch (e) {
            PM.toast(e.message || '注册失败', 'err');
        }
    });
})();
