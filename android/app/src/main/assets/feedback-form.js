(function configureFeedback(page, bug, requestKey) {
    if (window !== window.top || location.origin + location.pathname !== page ||
            document.getElementById('duo-feedback-layout')) return;
    const style = document.createElement('style');
    style.id = 'duo-feedback-layout';
    style.textContent = `
        .bitable-form:has(.form-content > form) > .form-banner,
        .bitable-form:has(.form-content > form) > .share-form-entry-header,
        .bitable-form > .form-bottom-wrapper,
        .bitable-form-sdk-wrapper:has(> .form-content > form) > :is(.form-title,.form-description)
            {display:none !important}
        .bitable-form-sdk-wrapper:has(> .form-content > form), .form-content:has(> form)
            {padding-top:0 !important; margin-top:0 !important}
        .bitable-form:has(.form-content > form) {display:flex;flex-direction:column}
        .bitable-form:has(.form-content > form) > * {flex-shrink:0}
        .bitable-form:has(.form-content > form) > .form-body
            {margin-bottom:0 !important; padding-bottom:8px !important}
        .form-content > form .form-submit-wrapper,
        .form-content > form .form-submit-wrapper > .ud__form__item__control
            {margin-bottom:0 !important}
        .bitable-form-sdk-wrapper .ud__form__item:has(label[title="APP运行日志"]) .attach-editor-upload
            {display:none}
        .duo-log-note {font:inherit;color:inherit;padding:4px 0}
    `;
    if (!bug) {
        // Feishu marks its empty editor with data-placeholder and removes it as users type.
        style.textContent += `
            .form-content > form .ud__form__item:has(label[title="联系方式"])
                [contenteditable="true"][data-placeholder]::before
                {content:"选填，请注明是 QQ 号还是微信号"}
        `;
    }
    document.head.append(style);
    // Feishu's generic file inputs omit accept. Bind MIME hints by the visible question,
    // so Android uses the matching system picker even when the page is re-rendered.
    const manualTypes = new Map([['相册附件','image/*,video/*'], ['LSPosed日志','.log,.txt,.zip']]);
    document.addEventListener('click', event => {
        const input = event.target.closest?.('input[type=file]');
        if (!input || !input.closest('.form-content > form') || input.accept) return;
        const label = input.closest('.ud__form__item')?.querySelector('label')?.textContent.trim();
        const types = manualTypes.get(label);
        if (types) input.accept = types;
    }, true);
    if (!bug) return;

    const fileName = 'RedMagicDuo-运行日志.zip';
    const noteText = '提交时可选择附带运行日志和功能状态码';
    let busy = false;
    let forward = false;
    let generation = 0;

    function logRow(form) {
        const labels = form.querySelectorAll('label[title="APP运行日志"]');
        if (labels.length !== 1 || labels[0].textContent.trim() !== 'APP运行日志') return null;
        return labels[0].closest('.ud__form__item');
    }
    function note(row, text) {
        if (!row) return;
        let item = row.querySelector('.duo-log-note');
        if (!item) {
            item = document.createElement('div');
            item.className = 'duo-log-note';
            item.setAttribute('role', 'status');
            row.querySelector('.ud__form__item__control')?.append(item);
        }
        if (item.textContent !== text) item.textContent = text;
    }
    function next(button) {
        forward = true;
        try { button.click(); } finally { forward = false; }
    }
    function hasFile(row) {
        return row && Array.from(row.querySelectorAll('.attach-item-title')).some(item =>
            item.title === fileName || item.textContent.trim() === fileName);
    }
    function checkDestination(row) {
        const inputs = row?.querySelectorAll('input[type=file]');
        return inputs?.length === 1 ? inputs[0] : null;
    }
    function setFailure(row, button, message) {
        note(row, message);
        let status = button.parentElement.querySelector('[data-duo-status]');
        if (!status) {
            status = document.createElement('p');
            status.dataset.duoStatus = 'true';
            status.setAttribute('role', 'status');
            button.before(status);
        }
        status.textContent = message;
        const skip = document.createElement('button');
        skip.type = 'button'; skip.textContent = '仅提交反馈';
        skip.className = button.className.replace(/\bform-submit\b/g, '');
        skip.onclick = () => { skip.remove(); next(button); };
        if (!button.parentElement.querySelector('[data-duo-skip]')) {
            skip.dataset.duoSkip = '1';
            button.after(skip);
        }

    }

    async function submit(button, form) {
        const attempt = generation;
        button.parentElement.querySelector('[data-duo-status]')?.remove();
        button.parentElement.querySelector('[data-duo-skip]')?.remove();
        const row = logRow(form);
        if (hasFile(row)) { next(button); return; }
        const input = checkDestination(row);
        if (!input) { setFailure(row, button, '当前飞书表单无法识别运行日志附件栏。'); return; }
        // The phone resolves this request only after the native submission dialog.
        const response = window.prompt(requestKey, '');
        if (!response) return;
        if (response === 'skip') { next(button); return; }
        if (response === 'failed') { setFailure(row, button, '当前没有可附带的运行日志，或日志生成失败。'); return; }
        try {
            const bytes = Uint8Array.from(atob(response), c => c.charCodeAt(0));
            const transfer = new DataTransfer();
            transfer.items.add(new File([bytes], fileName, {type:'application/zip'}));
            if (attempt !== generation || input !== checkDestination(logRow(form))) return;
            input.files = transfer.files;
            input.dispatchEvent(new Event('change', {bubbles:true}));
            note(row, '正在将运行日志加入附件栏…');
            const deadline = performance.now() + 35000;
            do {
                await new Promise(resolve => setTimeout(resolve, 200));
                if (attempt !== generation || !button.isConnected) return;
                const current = logRow(form);
                // The file is now staged in Feishu's own editor. Its submit handler owns
                // validation, any deferred upload and the final receipt.
                if (hasFile(current)) {
                    note(current, '已附带红魔Duo运行日志');
                    next(button);
                    return;
                }
            } while (performance.now() < deadline);
        } catch (_) { /* Feishu may have replaced the attachment editor. */ }
        setFailure(logRow(form), button, '日志尚未加入飞书附件栏，请重试或仅提交反馈。');
    }
    function intercept(event, button, form) {
        if (forward || !button || !form?.matches('.form-content > form')) return;
        event.preventDefault();
        event.stopImmediatePropagation();
        if (busy || !event.isTrusted) return;
        busy = true;
        submit(button, form).finally(() => { busy = false; });
    }
    document.addEventListener('click', event => {
        const button = event.target.closest?.('button.form-submit');
        if (button) intercept(event, button, button.form);
    }, true);
    document.addEventListener('submit', event => {
        const form = event.target;
        intercept(event, form.querySelector('button.form-submit'), form);
    }, true);
    const describe = () => {
        const form = document.querySelector('.form-content > form'), row = form && logRow(form);
        if (row && !row.querySelector('.duo-log-note') && checkDestination(row)) note(row, noteText);
    };
    describe();
    const observer = new MutationObserver(describe);
    observer.observe(document.body, {childList:true, subtree:true});
    window.addEventListener('pagehide', () => { generation++; observer.disconnect(); });
    window.addEventListener('pageshow', () => {
        observer.observe(document.body, {childList:true, subtree:true});
        describe();
    });
})
