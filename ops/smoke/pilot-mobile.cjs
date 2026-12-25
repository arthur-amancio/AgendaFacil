'use strict';

const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const path = require('node:path');
const { chromium } = require('playwright');

function required(name) {
    const value = process.env[name];
    if (!value) throw new Error('Missing ' + name);
    return value;
}

const base = new URL(required('SMOKE_BASE_URL'));
const email = required('SMOKE_USER_EMAIL');
const password = required('SMOKE_USER_PASSWORD');
assert.ok(['localhost', '127.0.0.1', '[::1]'].includes(base.hostname)
    && ['http:', 'https:'].includes(base.protocol), 'Smoke must target isolated local demo only');
assert.equal(email, 'admin@demo.local', 'Use only the seeded demo admin');
const suffix = String(Date.now()).slice(-7);
const contact = '1198' + suffix;
const formattedContact = '(' + contact.slice(0, 2) + ') ' + contact.slice(2, -4) + '-' + contact.slice(-4);
const originalName = 'Teste Inicial ' + suffix;
const publicName = 'Teste Público - Cliente de demonstração com sobrenome extenso ' + suffix;
const manualName = 'Atendimento no balcão com nome comprido ' + suffix;

function nextDate(iso, days) {
    const date = new Date(iso + 'T12:00:00Z');
    date.setUTCDate(date.getUTCDate() + days);
    return date.toISOString().slice(0, 10);
}

function brazilianDate(iso) {
    const [year, month, day] = iso.split('-');
    return day + '/' + month + '/' + year;
}

async function noOverflow(page, label) {
    await page.evaluate(() => document.fonts.ready);
    const measured = await page.evaluate(() => ({
        width: document.documentElement.clientWidth,
        scroll: Math.max(document.documentElement.scrollWidth, document.body.scrollWidth)
    }));
    assert.ok(measured.scroll <= measured.width + 1,
        label + ': horizontal overflow (' + measured.scroll + 'px vs ' + measured.width + 'px)');
}

async function captureEvidence(page, name) {
    if (!process.env.SMOKE_ARTIFACT_DIR) return;
    await fs.mkdir(process.env.SMOKE_ARTIFACT_DIR, { recursive: true });
    await page.screenshot({ path: path.join(process.env.SMOKE_ARTIFACT_DIR, name + '.png'), fullPage: true });
}

async function clickNav(page, locator, url) {
    await locator.click();
    try {
        await page.waitForURL(url, { waitUntil: 'domcontentloaded' });
    } catch (error) {
        const alerts = await page.locator('[role=alert]').allTextContents();
        error.message += ' | path=' + new URL(page.url()).pathname + '; alerts=' + alerts.map((alert) => alert.trim()).join(' | ');
        throw error;
    }
}

function mobilePage(page, label) {
    const url = new URL(page.url());
    assert.equal(url.origin, base.origin, label);
    assert.ok(!url.searchParams.has('customerName') && !url.searchParams.has('customerPhone') && !url.searchParams.has('reviewNonce')
        && !decodeURIComponent(url.href).includes(contact)
        && !decodeURIComponent(url.href).includes(originalName)
        && !decodeURIComponent(url.href).includes(publicName)
        && !decodeURIComponent(url.href).includes(manualName), label + ': PII must stay out of the URL');
}

async function reviewNonce(page) {
    const field = page.locator('form[action$="/confirmar"] input[type=hidden][name=reviewNonce]');
    assert.equal(await field.count(), 1, 'Review must include one server-issued nonce');
    const value = await field.inputValue();
    assert.ok(/^[0-9a-f]{64}$/.test(value), 'Review nonce must be 64 hex characters');
    assert.ok(!page.url().includes(value), 'Nonce must not appear in URL');
    const csrfFields = await page.locator('form[action$="/confirmar"] input[name=_csrf]').evaluateAll(fields => fields.map(field => field.value));
    assert.ok(csrfFields.length > 0 && csrfFields.every(value => value.length > 0 && value === csrfFields[0]),
        'Explicit and framework-injected CSRF fields must carry the same nonempty token');
    return value;
}

async function run() {
    const browser = await chromium.launch();
    let page;
    let phase = 'public catalog';
    try {
        const context = await browser.newContext({
            viewport: { width: 390, height: 844 },
            deviceScaleFactor: 1,
            isMobile: true,
            hasTouch: true,
            serviceWorkers: 'block'
        });
        await context.route('**/*', (route) => {
            if (new URL(route.request().url()).origin === base.origin) return route.continue();
            return route.abort();
        });
        page = await context.newPage();
        page.setDefaultTimeout(10000);
        const heroImage = page.waitForResponse(response =>
            new URL(response.url()).pathname === '/img/barbearia-fundo.webp');
        await page.goto(new URL('/agenda/agenda-demo', base).href);
        const imageResponse = await heroImage;
        assert.equal(imageResponse.status(), 200);
        assert.match(imageResponse.headers()['content-type'], /image\/webp/);
        const hero = page.locator('.public-hero.barber-hero');
        assert.ok(await hero.isVisible());
        assert.ok(await hero.getByRole('heading', { level: 1 }).isVisible());
        assert.ok(await page.getByText('Imagem ilustrativa', { exact: true }).isVisible());
        const imageDecoded = await hero.evaluate(async (node) => {
            const background = getComputedStyle(node).backgroundImage;
            const match = background.match(/url\(["']?([^"')]+)["']?\)/);
            if (!match) return false;
            const image = new Image();
            image.src = match[1];
            await image.decode();
            return image.naturalWidth > 0 && image.naturalHeight > 0;
        });
        assert.ok(imageDecoded, 'Hero WebP must decode');
        for (const width of [320, 390, 1440]) {
            await page.setViewportSize({ width, height: width < 500 ? 844 : 960 });
            await noOverflow(page, 'public hero at ' + width + 'px');
            const minimumContrast = await hero.evaluate((node, mobile) => {
                const css = getComputedStyle(node);
                const stops = [...css.backgroundImage.matchAll(/rgba\((\d+),\s*(\d+),\s*(\d+),\s*([\d.]+)\)/g)];
                const alpha = mobile ? .76 : .92;
                if (!stops.some(stop => +stop[4] === alpha && +stop[1] === 20 && +stop[2] === 27 && +stop[3] === 35)) return 0;
                const copy = node.querySelector('.public-hero-copy');
                const bounds = node.getBoundingClientRect(), copyBounds = copy.getBoundingClientRect();
                if (!mobile && copyBounds.right > bounds.left + .61 * bounds.width) return 0;
                // Worst case: white image under the weakest overlay where text appears.
                const bg = [20, 27, 35].map(channel => alpha * channel + (1 - alpha) * 255);
                const rgb = (value) => value.match(/\d+(?:\.\d+)?/g).slice(0, 3).map(Number);
                const luminance = (color) => color.map(channel => channel / 255)
                    .map(channel => channel <= .04045 ? channel / 12.92 : Math.pow((channel + .055) / 1.055, 2.4))
                    .reduce((sum, channel, i) => sum + channel * [.2126, .7152, .0722][i], 0);
                const contrast = (a, b) => {
                    const values = [luminance(a), luminance(b)].sort((a, b) => b - a);
                    return (values[0] + .05) / (values[1] + .05);
                };
                const ratio = [...copy.querySelectorAll('.eyebrow, h1, p, .public-location span, .public-location strong')]
                    .map(text => contrast(rgb(getComputedStyle(text).color), bg));
                const caption = node.querySelector('.barber-hero-caption');
                ratio.push(contrast(rgb(getComputedStyle(caption).color), rgb(getComputedStyle(caption).backgroundColor)));
                return Math.min(...ratio);
            }, width <= 700);
            assert.ok(minimumContrast >= 4.5, 'Hero text contrast at ' + width + 'px: ' + minimumContrast);
            console.log('Hero worst-case contrast at ' + width + 'px: ' + minimumContrast.toFixed(2));
            const firstCta = await page.locator('.service-choice .choice-action').first().boundingBox();
            console.log('First service action bottom at ' + width + 'px: ' + (firstCta.y + firstCta.height));
            if (width <= 390) assert.ok(firstCta.y + firstCta.height <= 844, 'First service action fits in mobile viewport');
            await captureEvidence(page, 'public-hero-' + width);
        }
        await page.setViewportSize({ width: 390, height: 844 });
        await noOverflow(page, 'public hero after returning to 390px');
        phase = 'public chooser with multiple professionals';
        const multiService = page.locator('.service-choice').filter({ hasText: 'Atendimento Completo' });
        await clickNav(page, multiService, /\/profissionais$/);
        assert.equal(await page.locator('.professional-choice').count(), 2);
        assert.equal(await page.locator('.stepper-mobile-summary strong').innerText(), 'Profissional');
        await clickNav(page, page.locator('.professional-choice').first(), /\/horarios(?:\?|$)/);
        assert.equal(await page.locator('.stepper-mobile-summary strong').innerText(), 'Data e horário');
        await clickNav(page, page.getByRole('link', { name: /Trocar profissional/ }), /\/profissionais$/);
        assert.equal(await page.locator('.professional-choice').count(), 2);
        await clickNav(page, page.getByRole('link', { name: /Voltar para serviços/ }), /\/agenda\/agenda-demo$/);
        phase = 'public empty professional chooser';
        const zeroService = page.locator('.service-choice').filter({ hasText: 'Serviço sem profissional (smoke)' });
        await clickNav(page, zeroService, /\/profissionais$/);
        assert.ok(await page.getByText('Nenhum profissional disponível', { exact: true }).isVisible());
        assert.equal(await page.locator('.professional-choice').count(), 0);
        await noOverflow(page, phase);
        await captureEvidence(page, 'public-no-professionals');
        await clickNav(page, page.getByRole('link', { name: /Voltar para serviços/ }), /\/agenda\/agenda-demo$/);
        // V5 provides exactly one professional for Atendimento Rápido.
        const service = page.locator('.service-choice').filter({ hasText: 'Atendimento Rápido' });
        assert.equal(await service.count(), 1, 'Seed must expose the exclusive service');
        const serviceId = new URL(await service.getAttribute('href'), base).pathname.match(/servicos\/(\d+)/)[1];
        phase = 'exclusive professional / slots';
        await clickNav(page, service, /\/horarios(?:\?|$)/);
        const slotsUrl = new URL(page.url());
        const professionalId = slotsUrl.pathname.match(/profissionais\/(\d+)/)[1];
        assert.equal(await page.locator('.professional-choice').count(), 0);
        const today = await page.locator('.quick-date.is-today').getAttribute('data-quick-date');
        assert.equal(await page.locator('#booking-date').inputValue(), brazilianDate(today));
        assert.equal(await page.locator('.stepper-mobile-summary strong').innerText(), 'Data e horário');
        assert.doesNotMatch(await page.locator('.booking-stepper').innerText(), /Etapas? \d/);
        assert.equal(await page.locator('.quick-date').count(), 7);
        assert.equal(await page.locator('[data-quick-date="' + today + '"]').getAttribute('aria-current'), 'date');
        assert.ok((await page.locator('[data-quick-date="' + today + '"]').innerText()).includes('Hoje'));
        assert.match(await page.locator('[data-quick-date="' + today + '"] strong').innerText(), /^\d{2}\/\d{2}$/);
        const tomorrow = nextDate(today, 1);
        const distantDate = nextDate(today, 8);
        const dayUrl = (date) => {
            const url = new URL(slotsUrl);
            url.searchParams.set('date', date);
            url.hash = 'horarios-disponiveis';
            return url.href;
        };
        const otherDateUrl = (date) => {
            const url = new URL(slotsUrl);
            url.searchParams.set('dateBr', brazilianDate(date));
            url.hash = 'horarios-disponiveis';
            return url.href;
        };
        async function assertSlotsInView(targetPage) {
            await targetPage.waitForFunction(() => {
                const target = document.querySelector('#horarios-disponiveis');
                const rect = target.getBoundingClientRect();
                const first = document.querySelector('a.slot.available');
                const firstRect = first?.getBoundingClientRect();
                const atScrollLimit = window.scrollY + innerHeight >= document.documentElement.scrollHeight - 2;
                return document.activeElement === target && rect.top >= -1 && rect.bottom <= innerHeight
                    && (rect.top <= 32 || atScrollLimit)
                    && (!firstRect || (firstRect.top >= 0 && firstRect.bottom <= innerHeight));
            });
        }
        async function captureVisibleSlots(targetPage, name) {
            if (!process.env.SMOKE_ARTIFACT_DIR) return;
            await fs.mkdir(process.env.SMOKE_ARTIFACT_DIR, { recursive: true });
            await targetPage.screenshot({ path: path.join(process.env.SMOKE_ARTIFACT_DIR, name + '.png') });
        }
        async function chooseQuickDate(date) {
            await clickNav(page, page.locator('[data-quick-date="' + date + '"]'), dayUrl(date));
            assert.equal(await page.locator('#booking-date').inputValue(), brazilianDate(date));
            assert.equal(await page.locator('[data-quick-date="' + date + '"]').getAttribute('aria-current'), 'date');
            assert.equal(new URL(page.url()).hash, '#horarios-disponiveis');
            await assertSlotsInView(page);
        }
        async function chooseOtherDate(date) {
            const field = page.locator('#booking-date');
            await field.fill(brazilianDate(date));
            assert.equal(await field.inputValue(), brazilianDate(date), 'Typed date is retained before submission');
            assert.equal(await field.evaluate(input => input.checkValidity()), true, 'Valid date passes browser validation');
            await clickNav(page, page.getByRole('button', { name: 'Ver horários desta data' }), otherDateUrl(date));
            assert.equal(await page.locator('#booking-date').inputValue(), brazilianDate(date));
            assert.equal(new URL(page.url()).hash, '#horarios-disponiveis');
            await assertSlotsInView(page);
        }
        // Investigate the transient blank frame without changing the navigation.
        const traceDirectory = process.env.SMOKE_ARTIFACT_DIR;
        if (traceDirectory) {
            await fs.mkdir(traceDirectory, { recursive: true });
            await context.tracing.start({ screenshots: true, snapshots: true, sources: false });
        }
        try {
            const start = Date.now();
            await chooseQuickDate(tomorrow);
            console.log('Public GET date navigation to focused result: ' + (Date.now() - start) + ' ms (test runner with trace)');
        } finally {
            if (traceDirectory) await context.tracing.stop({ path: path.join(traceDirectory, 'public-date-navigation.zip') });
        }
        assert.equal(await page.locator('[data-quick-date="' + today + '"]').getAttribute('aria-current'), null);
        await clickNav(page, page.getByRole('link', { name: 'Trocar data', exact: true }), /#date-picker-title$/);
        await page.waitForFunction(() => {
            const rect = document.getElementById('date-picker-title').getBoundingClientRect();
            return rect.top >= -1 && rect.bottom <= innerHeight;
        });
        // Browser posts a syntactically valid but impossible date; no available links are shown.
        await page.locator('#booking-date').fill('31/02/2030');
        const invalidDateResponse = page.waitForResponse(response => response.url().includes('dateBr=31%2F02%2F2030'));
        await page.getByRole('button', { name: 'Ver horários desta data' }).click();
        assert.equal((await invalidDateResponse).status(), 400);
        await page.getByRole('alert').filter({ hasText: 'Data inválida' }).waitFor({ state: 'visible' });
        assert.equal(await page.locator('a.slot.available').count(), 0);
        assert.equal(await page.locator('#booking-date').getAttribute('aria-invalid'), 'true');
        await assertSlotsInView(page);
        const correctionField = page.locator('#booking-date');
        await correctionField.focus();
        await page.evaluate(async () => {
            window.dispatchEvent(new HashChangeEvent('hashchange'));
            await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
        });
        assert.equal(await correctionField.evaluate(input => input === document.activeElement), true,
            'Delayed fragment focus never interrupts date correction');
        await chooseOtherDate(distantDate);
        assert.equal(await page.locator('.quick-date[aria-current="date"]').count(), 0);

        let chosenDate;
        let times;
        // Choose a future day based on server date; exercise real links and GET form.
        for (let offset = 1; offset <= 9; offset++) {
            chosenDate = nextDate(today, offset);
            if (offset <= 6) await chooseQuickDate(chosenDate);
            else await chooseOtherDate(chosenDate);
            times = await page.locator('a.slot.available').evaluateAll((links) => links.map((link) =>
                new URL(link.href).searchParams.get('time')));
            if (times.length >= 5) break;
        }
        assert.ok(times.length >= 5, 'Seed must offer enough future slots for booking and copy checks');
        // Native anchors continue to work with JavaScript disabled.
        const publicNoJsContext = await browser.newContext({
            viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, javaScriptEnabled: false
        });
        await publicNoJsContext.route('**/*', route =>
            new URL(route.request().url()).origin === base.origin ? route.continue() : route.abort());
        const publicNoJs = await publicNoJsContext.newPage();
        await publicNoJs.goto(new URL('/agenda/agenda-demo', base).href);
        await clickNav(publicNoJs, publicNoJs.locator('.service-choice').filter({ hasText: 'Atendimento Rápido' }), /\/horarios(?:\?|$)/);
        const nativeQuickDate = publicNoJs.locator('[data-quick-date="' + tomorrow + '"]');
        await clickNav(publicNoJs, nativeQuickDate, dayUrl(tomorrow));
        assert.equal(await publicNoJs.locator('#booking-date').inputValue(), brazilianDate(tomorrow));
        assert.equal(await nativeQuickDate.getAttribute('aria-current'), 'date');
        await publicNoJs.locator('#booking-date').fill(brazilianDate(chosenDate));
        await clickNav(publicNoJs, publicNoJs.getByRole('button', { name: 'Ver horários desta data' }), otherDateUrl(chosenDate));
        assert.equal(await publicNoJs.locator('#booking-date').inputValue(), brazilianDate(chosenDate));
        assert.equal(new URL(publicNoJs.url()).hash, '#horarios-disponiveis');
        await publicNoJs.waitForLoadState('load');
        const nativeHeading = publicNoJs.locator('#horarios-disponiveis');
        const nativeInView = box => box && box.y + box.height > 0 && box.y < 844;
        let noJsHeading = await nativeHeading.boundingBox();
        // Browser fragment scrolling is native without JS and can settle after load.
        for (let attempt = 0; attempt < 15 && !nativeInView(noJsHeading); attempt++) {
            await new Promise(resolve => setTimeout(resolve, 100));
            noJsHeading = await nativeHeading.boundingBox();
        }
        console.log('Native fragment without JS: ' + JSON.stringify(noJsHeading));
        // If this browser does not move to its fragment automatically, ordinary scrolling
        // still exposes exactly the same GET result, links and native disclosure.
        if (!nativeInView(noJsHeading)) {
            await nativeHeading.scrollIntoViewIfNeeded();
            assert.ok(nativeInView(await nativeHeading.boundingBox()), 'Native result remains reachable by scrolling');
        }
        assert.equal(await publicNoJs.locator('a.slot.available').count(), times.length);
        await clickNav(publicNoJs, publicNoJs.locator('a.slot.available').first(), /\/dados\?/);
        assert.ok(await publicNoJs.locator('#customer-name').isVisible());
        await noOverflow(publicNoJs, 'public data without JS');
        await publicNoJs.locator('#customer-name').fill(originalName);
        await publicNoJs.locator('#customer-phone').fill(contact);
        await clickNav(publicNoJs, publicNoJs.getByRole('button', { name: 'Revisar agendamento' }), /\/revisar$/);
        assert.ok(await publicNoJs.getByText(originalName, { exact: true }).isVisible());
        assert.ok(await publicNoJs.getByText(formattedContact, { exact: true }).isVisible());
        assert.equal(await publicNoJs.locator('input[name=customerPhone]').inputValue(), contact);
        const nonceNoJs = await reviewNonce(publicNoJs);
        await noOverflow(publicNoJs, 'public review without JS');
        mobilePage(publicNoJs, 'public review without JS');
        await clickNav(publicNoJs, publicNoJs.getByRole('button', { name: 'Voltar e corrigir' }), /\/editar$/);
        assert.equal(await publicNoJs.locator('#customer-name').inputValue(), originalName);
        assert.equal(await publicNoJs.locator('#customer-phone').inputValue(), contact);
        assert.equal(await publicNoJs.locator('input[name=reviewNonce]').count(), 0);
        await clickNav(publicNoJs, publicNoJs.getByRole('button', { name: 'Revisar agendamento' }), /\/revisar$/);
        assert.ok(await reviewNonce(publicNoJs) !== nonceNoJs, 'Re-review issues a different nonce without JS');
        await clickNav(publicNoJs, publicNoJs.getByRole('button', { name: 'Voltar e corrigir' }), /\/editar$/);
        await clickNav(publicNoJs, publicNoJs.getByRole('link', { name: /Trocar horário/ }), dayUrl(chosenDate));
        // Keep this read-only context for the occupied-day disclosure check below.

        const availableLinks = page.locator('a.slot.available');
        assert.equal(await availableLinks.count(), times.length);
        assert.equal(await page.locator('link[rel=stylesheet][href*="public-slots.css"]').count(), 1);
        assert.ok(await page.locator('.slot-period-title').count() > 0);
        for (const link of await availableLinks.all()) {
            const start = (await link.locator('b').innerText()).trim();
            const end = (await link.locator('span').innerText()).trim();
            assert.equal(await link.getAttribute('aria-label'), 'Escolher horário ' + start + ' ' + end);
        }
        for (const width of [320, 390, 1440]) {
            await page.setViewportSize({ width, height: width < 500 ? 844 : 960 });
            await page.reload({ waitUntil: 'load' });
            await assertSlotsInView(page);
            await noOverflow(page, 'public slots at ' + width + 'px');
            assert.equal(await page.locator('#booking-date').inputValue(), brazilianDate(chosenDate));
            assert.equal(await page.locator('.quick-date').count(), 7);
            assert.equal(await availableLinks.count(), times.length);
            await captureVisibleSlots(page, 'public-slots-position-' + width);
            await captureEvidence(page, 'public-slots-' + width);
        }
        await page.setViewportSize({ width: 390, height: 844 });
        await noOverflow(page, 'public slots after returning to 390px');
        await availableLinks.first().focus();
        assert.equal(await availableLinks.first().evaluate((link) => link === document.activeElement), true);
        await page.emulateMedia({ reducedMotion: 'reduce' });
        assert.equal(await availableLinks.first().evaluate((link) => getComputedStyle(link).transitionDuration), '0s');
        await page.emulateMedia({ reducedMotion: 'no-preference' });
        async function checkCompactSummary(targetPage, phaseLabel, buttonName, expectedLabels) {
            const summary = targetPage.locator('.booking-summary.inline');
            const stylesheet = targetPage.locator('link[rel=stylesheet][href*="public-compact-summary.css"]');
            assert.equal(await stylesheet.count(), 1);
            await targetPage.waitForFunction(() => document.querySelector('link[href*="public-compact-summary.css"]').sheet);
            const entries = await summary.locator('dl > div').evaluateAll(rows => rows.map(row => ({
                label: row.querySelector('dt').textContent.trim(), value: row.querySelector('dd').textContent.trim()
            })));
            for (const label of expectedLabels) assert.ok(entries.some(entry => entry.label === label && entry.value), phaseLabel + ': ' + label);
            assert.equal(entries.find(entry => entry.label === 'Data').value, brazilianDate(chosenDate));
            assert.equal(entries.find(entry => entry.label === 'Horário').value, times[0].slice(0, 5));
            const price = entries.find(entry => entry.label === 'Valor');
            if (price) assert.match(price.value, /^R\$\s*[\d.]+,\d{2}$/);
            for (const width of [320, 390, 1440]) {
                await targetPage.setViewportSize({ width, height: width < 500 ? 844 : 960 });
                await noOverflow(targetPage, phaseLabel + ' at ' + width + 'px');
                const measurement = await summary.evaluate(async box => {
                    const sheet = document.querySelector('link[href*="public-compact-summary.css"]').sheet;
                    const settle = () => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
                    await settle();
                    const compact = box.getBoundingClientRect().height;
                    const columns = getComputedStyle(box.querySelector('dl')).gridTemplateColumns.split(' ').length;
                    const visible = [...box.querySelectorAll('dt, dd')].every(el => {
                        const rect = el.getBoundingClientRect();
                        return rect.width > 0 && rect.height > 0
                            && el.scrollWidth <= el.clientWidth + 1 && getComputedStyle(el).visibility === 'visible';
                    });
                    let original;
                    try {
                        sheet.disabled = true;
                        await settle();
                        original = box.getBoundingClientRect().height;
                    } finally {
                        sheet.disabled = false;
                        await settle();
                    }
                    return { compact, original, columns, visible };
                });
                assert.ok(measurement.visible, phaseLabel + ': all labels/values visible at ' + width + 'px');
                if (width <= 700) {
                    assert.equal(measurement.columns, 1);
                    assert.ok(measurement.compact <= measurement.original * .9,
                        phaseLabel + ': summary height should shrink by >=10% at ' + width + 'px: ' + JSON.stringify(measurement));
                } else {
                    assert.equal(measurement.columns, 2);
                    assert.ok(Math.abs(measurement.compact - measurement.original) <= 1,
                        phaseLabel + ': desktop layout remains unchanged');
                }
                console.log(phaseLabel + ' summary at ' + width + 'px: ' +
                    measurement.original.toFixed(1) + ' → ' + measurement.compact.toFixed(1) + ' px');
                assert.deepEqual(await summary.locator('dl > div').evaluateAll(rows => rows.map(row => ({
                    label: row.querySelector('dt').textContent.trim(), value: row.querySelector('dd').textContent.trim()
                }))), entries, phaseLabel + ': layout must never alter booking summary values');
                const cta = targetPage.getByRole('button', { name: buttonName, exact: true });
                assert.ok((await cta.boundingBox()).height >= 44, 'CTA target must be at least 44px');
                await captureEvidence(targetPage, phaseLabel + '-' + width);
            }
            await targetPage.setViewportSize({ width: 390, height: 844 });
            await targetPage.emulateMedia({ reducedMotion: 'reduce' });
            const cta = targetPage.getByRole('button', { name: buttonName, exact: true });
            await cta.focus();
            assert.equal(await cta.evaluate(el => document.activeElement === el), true);
            assert.equal(await cta.evaluate(el => getComputedStyle(el).transitionDuration), '0s');
            await targetPage.emulateMedia({ reducedMotion: 'no-preference' });
            await noOverflow(targetPage, phaseLabel + ' back at 390px');
        }
        await clickNav(page, availableLinks.first(), /\/dados\?/);
        await checkCompactSummary(page, 'public-data-compact', 'Revisar agendamento',
            ['Serviço', 'Duração', 'Profissional', 'Data', 'Horário']);
        await page.locator('#customer-name').fill(originalName);
        const customerPhone = page.locator('#customer-phone');
        await customerPhone.fill(contact);
        assert.equal(await customerPhone.inputValue(), contact, 'Typing/paste is not rewritten');
        await customerPhone.blur();
        assert.equal(await customerPhone.inputValue(), formattedContact);
        await noOverflow(page, 'public data');

        phase = 'review and edit round trip';
        await clickNav(page, page.getByRole('button', { name: 'Revisar agendamento' }), /\/revisar$/);
        assert.ok((await page.locator('main').innerText()).includes(originalName));
        await checkCompactSummary(page, 'public-review-compact', 'Confirmar agendamento',
            ['Serviço', 'Duração', 'Profissional', 'Data', 'Horário', 'Pessoa atendida', 'WhatsApp de contato']);
        assert.equal(await page.locator('input[name=customerName]').inputValue(), originalName);
        assert.equal(await page.locator('input[name=customerPhone]').inputValue(), formattedContact);
        const initialReviewNonce = await reviewNonce(page);
        mobilePage(page, phase);
        await noOverflow(page, phase);
        await clickNav(page, page.getByRole('button', { name: 'Voltar e corrigir' }), /\/editar$/);
        assert.equal(await page.locator('#customer-name').inputValue(), originalName);
        assert.equal(await page.locator('#customer-phone').inputValue(), formattedContact);
        assert.equal(await page.locator('input[name=reviewNonce]').count(), 0);
        mobilePage(page, phase);
        await page.locator('#customer-name').fill(publicName);
        await clickNav(page, page.getByRole('button', { name: 'Revisar agendamento' }), /\/revisar$/);
        assert.ok((await page.locator('main').innerText()).includes(publicName));
        const finalReviewNonce = await reviewNonce(page);
        assert.ok(finalReviewNonce !== initialReviewNonce, 'Editing requires a new reviewed nonce');
        await clickNav(page, page.getByRole('button', { name: 'Confirmar agendamento' }), /\/sucesso\//);
        assert.equal(await page.locator('.stepper-mobile-summary strong').innerText(), 'Pedido enviado');
        const receiptUrl = page.url();
        assert.ok(!receiptUrl.includes(finalReviewNonce) && !receiptUrl.includes(initialReviewNonce));
        const receiptStatus = (await page.locator('.status-label').innerText()).trim();
        assert.match(receiptStatus, /^(Pendente|Confirmado)$/);
        const pixButton = page.getByRole('button', { name: 'Pagar agora com Pix' });
        if (receiptStatus === 'Confirmado') {
            assert.ok(await pixButton.isVisible());
            assert.ok(await pixButton.isDisabled());
            assert.ok(await page.getByText('Você pode pagar na barbearia no dia do atendimento.').isVisible());
        } else {
            assert.equal(await pixButton.count(), 0);
        }
        assert.ok((await page.locator('main').innerText()).includes(publicName));
        mobilePage(page, 'public receipt');
        await noOverflow(page, 'public receipt');

        phase = 'admin login and selected day';
        await page.goto(new URL('/login', base).href);
        await page.locator('[name=email]').fill(email);
        await page.locator('[name=password]').fill(password);
        await clickNav(page, page.getByRole('button', { name: 'Entrar', exact: true }), /\/panel(?:\?|$)/);

        phase = 'panel dashboard responsive summary';
        await page.goto(new URL('/panel/resumo', base).href);
        assert.equal(new URL(page.url()).pathname, '/panel/resumo');
        assert.ok((await page.locator('.dashboard-today-list').count() === 1
                && await page.locator('.dashboard-today-item').count() > 0)
                || await page.locator('.dashboard-today-empty').count() === 1,
            'Dashboard must show today appointments or the empty state');
        assert.equal(await page.locator('link[rel=stylesheet][href*="panel-dashboard.css"]').count(), 1,
            'Panel dashboard stylesheet must load');
        assert.equal(await page.getByText('Telefone de contato', { exact: true }).count(), 0,
            'Phone detail must stay outside the dashboard summary');
        for (const width of [320, 390, 1440]) {
            await page.setViewportSize({ width, height: width < 500 ? 844 : 960 });
            await noOverflow(page, 'panel dashboard at ' + width + 'px');
            await captureEvidence(page, 'panel-dashboard-' + width);
        }
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto(new URL('/panel', base).href);

        phase = 'daily panel compact navigation';
        const menuSummary = page.locator('.panel-menu-disclosure > summary');
        assert.equal(await page.getByRole('link', { name: 'Agenda do dia' }).isVisible(), true,
            'Daily agenda stays visible on mobile');
        assert.equal(await page.getByRole('link', { name: 'Agenda', exact: true }).isVisible(), true,
            'Weekly agenda stays visible on mobile');
        assert.equal(await page.getByRole('button', { name: 'Sair' }).isVisible(), true,
            'Logout stays visible on mobile');
        assert.equal(await menuSummary.isVisible(), true, 'Secondary menu disclosure is visible');
        assert.equal(await page.getByRole('link', { name: 'Clientes', exact: true }).isVisible(), false,
            'Secondary destinations start collapsed');
        await menuSummary.focus();
        await page.keyboard.press('Enter');
        assert.equal(await page.getByRole('link', { name: 'Clientes', exact: true }).isVisible(), true,
            'Keyboard can open secondary navigation');
        await page.keyboard.press('Enter');
        const noJsContext = await browser.newContext({
            viewport: { width: 390, height: 844 },
            deviceScaleFactor: 1,
            isMobile: true,
            hasTouch: true,
            serviceWorkers: 'block',
            javaScriptEnabled: false
        });
        await noJsContext.route('**/*', (route) => {
            if (new URL(route.request().url()).origin === base.origin) return route.continue();
            return route.abort();
        });
        const noJsPage = await noJsContext.newPage();
        noJsPage.setDefaultTimeout(10000);
        await noJsPage.goto(new URL('/login', base).href);
        await noJsPage.locator('[name=email]').fill(email);
        await noJsPage.locator('[name=password]').fill(password);
        await clickNav(noJsPage, noJsPage.getByRole('button', { name: 'Entrar', exact: true }), /\/panel(?:\?|$)/);
        const noJsMenuSummary = noJsPage.locator('.panel-menu-disclosure > summary');
        assert.equal(await noJsMenuSummary.isVisible(), true, 'Disclosure is visible without JavaScript');
        assert.equal(await noJsPage.getByRole('link', { name: 'Clientes', exact: true }).isVisible(), true,
            'Secondary destinations stay accessible without JavaScript');
        await noJsMenuSummary.focus();
        await noJsPage.keyboard.press('Enter');
        assert.equal(await noJsPage.getByRole('link', { name: 'Clientes', exact: true }).isVisible(), false,
            'Native disclosure closes with keyboard when JavaScript is disabled');
        await noJsPage.keyboard.press('Enter');
        assert.equal(await noJsPage.getByRole('link', { name: 'Clientes', exact: true }).isVisible(), true,
            'Native disclosure reopens with keyboard when JavaScript is disabled');
        await noJsContext.close();
        for (const width of [320, 390]) {
            await page.setViewportSize({ width, height: 844 });
            await noOverflow(page, 'daily panel navigation at ' + width + 'px');
            assert.equal(await page.getByRole('link', { name: 'Agenda do dia' }).isVisible(), true);
            assert.equal(await page.getByRole('link', { name: 'Agenda', exact: true }).isVisible(), true);
            assert.equal(await page.getByRole('button', { name: 'Sair' }).isVisible(), true);
        }
        await page.setViewportSize({ width: 1440, height: 960 });
        await noOverflow(page, 'daily panel navigation at 1440px');
        assert.equal(await menuSummary.isVisible(), false, 'Desktop does not show the disclosure trigger');
        // The matchMedia change event opens the native disclosure asynchronously after resize.
        const desktopClients = page.getByRole('link', { name: 'Clientes', exact: true });
        await desktopClients.waitFor({ state: 'visible' });
        assert.equal(await page.locator('.panel-menu-disclosure').evaluate(menu => menu.open), true);
        assert.equal(await desktopClients.isVisible(), true,
            'Desktop keeps secondary navigation visible');
        assert.equal(await page.getByRole('button', { name: 'Sair' }).isVisible(), true);
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto(new URL('/panel', base).href);

        const dateDetails = page.locator('.daily-date-disclosure');
        const dateSummary = dateDetails.locator('summary');
        assert.equal(await dateSummary.isVisible(), true, 'Compact Outra data control stays visible');
        assert.match(await dateSummary.innerText(), /DD\/MM\/AAAA/);
        assert.equal(await dateDetails.locator('[name=datePtBr]').isVisible(), false,
            'Arbitrary date field starts collapsed');
        await dateSummary.focus();
        await page.keyboard.press('Enter');
        const dayForm = page.locator('.daily-date-form');
        const ptBrInput = dayForm.locator('[name=datePtBr]');
        assert.equal(await ptBrInput.isVisible(), true, 'Keyboard opens the date form');
        assert.equal(await ptBrInput.getAttribute('inputmode'), 'text',
            'Mobile keyboard must allow typing the slashes in a Brazilian date');
        await ptBrInput.fill('31/02/2030');
        await clickNav(page, dayForm.getByRole('button', { name: 'Ver dia' }), /\/panel\?datePtBr=31%2F02%2F2030#daily-agenda$/);
        assert.equal(await page.getByRole('alert').filter({ hasText: 'Digite uma data válida' }).isVisible(), true,
            'Impossible dates get a friendly validation error');
        assert.equal(await ptBrInput.inputValue(), '31/02/2030', 'Invalid date remains available for correction');
        await ptBrInput.fill('');
        await ptBrInput.pressSequentially(brazilianDate(chosenDate), { delay: 20 });
        await clickNav(page, dayForm.getByRole('button', { name: 'Ver dia' }), new RegExp('/panel\\?date=' + chosenDate + '#daily-agenda$'));
        assert.equal(new URL(page.url()).searchParams.get('date'), chosenDate);
        assert.equal(new URL(page.url()).hash, '#daily-agenda', 'Date picker returns to the agenda');
        assert.equal(await page.getByRole('heading', { level: 1 }).innerText(), 'Agenda do dia');
        assert.ok((await page.locator('.daily-header .page-subtitle').innerText()).includes(brazilianDate(chosenDate)),
            'Selected date stays visibly formatted in Brazilian order');
        const booking = page.locator('.daily-item').filter({ hasText: publicName });
        assert.equal(await booking.count(), 1);
        assert.ok(!(await page.locator('main').innerText()).includes(contact));
        for (const width of [320, 390, 1440]) {
            await page.setViewportSize({ width, height: width < 500 ? 844 : 960 });
            await noOverflow(page, 'daily agenda at ' + width + 'px');
            assert.equal(await page.locator('#daily-agenda-date time').innerText(), brazilianDate(chosenDate));
            assert.equal(await page.locator('.daily-results-count').innerText(), String(await page.locator('.daily-item').count()));
            await captureEvidence(page, 'daily-agenda-' + width);
        }
        await page.setViewportSize({ width: 390, height: 844 });
        await noOverflow(page, phase);
        const nextDayLink = page.getByRole('link', { name: 'Próximo dia', exact: true });
        await clickNav(page, nextDayLink, /\/panel\?date=.*#daily-agenda$/);
        assert.equal(new URL(page.url()).searchParams.get('date'), nextDate(chosenDate, 1));
        assert.equal(new URL(page.url()).hash, '#daily-agenda', 'Day navigation keeps the agenda anchor');
        assert.equal(await page.locator('#daily-agenda').evaluate((agenda) => document.activeElement === agenda), true,
            'Day navigation moves focus to the agenda target');
        assert.equal(await page.locator('#daily-agenda-date time').innerText(), brazilianDate(nextDate(chosenDate, 1)));
        assert.equal(await page.locator('.daily-results-count').innerText(), String(await page.locator('.daily-item').count()));
        await page.waitForFunction(() => {
            const rect = document.getElementById('daily-agenda-date').getBoundingClientRect();
            return rect.top >= -1 && rect.bottom <= innerHeight;
        });
        await captureVisibleSlots(page, 'daily-next-date-visible-390');
        await page.goto(new URL('/panel?date=' + chosenDate, base).href);
        await clickNav(page, booking, /\/panel\/appointments\/\d+/);
        assert.match(await page.getByRole('heading', { level: 1 }).innerText(), /Teste Público/);
        assert.ok(await page.getByText('Telefone de contato').isVisible());
        await noOverflow(page, 'admin detail');
        await clickNav(page, page.getByRole('link', { name: 'Voltar para o dia' }), /\/panel\?date=/);
        assert.equal(new URL(page.url()).searchParams.get('date'), chosenDate);

        phase = 'manual booking on selected day';
        await clickNav(page, page.getByRole('link', { name: 'Novo agendamento' }), /\/panel\/appointments\/new/);
        const form = page.locator('form.admin-form');
        assert.equal(await form.locator('[name=date]').inputValue(), chosenDate);
        await noOverflow(page, phase);
        await form.locator('[name=customerName]').fill(manualName);
        await form.locator('[name=customerPhone]').fill(contact);
        await form.locator('[name=serviceId]').selectOption(serviceId);
        await form.locator('[name=professionalId]').selectOption(professionalId);
        // Use a separated slot so it cannot overlap the 30-minute public booking.
        const manualTime = times.at(-1);
        await form.locator('[name=time]').fill(manualTime.slice(0, 5));
        await clickNav(page, form.getByRole('button', { name: 'Confirmar agendamento' }), /\/panel\?date=/);
        assert.equal(new URL(page.url()).searchParams.get('date'), chosenDate);
        assert.equal(await page.locator('.daily-item').filter({ hasText: manualName }).count(), 1);
        assert.equal(await page.locator('.daily-item').filter({ hasText: publicName }).count(), 1,
            'A shared contact must not rename an earlier booking');
        mobilePage(page, phase);

        phase = 'weekly calendar navigation';
        const weekUrl = new URL('/panel/agenda', base);
        weekUrl.searchParams.set('startDate', chosenDate);
        weekUrl.searchParams.set('endDate', nextDate(chosenDate, 2));
        weekUrl.searchParams.set('calendarStart', chosenDate);
        weekUrl.searchParams.set('selectedDate', chosenDate);
        weekUrl.searchParams.set('professionalId', professionalId);
        await page.goto(weekUrl.href, { waitUntil: 'domcontentloaded' });
        assert.equal(new URL(page.url()).searchParams.get('startDate'), chosenDate);
        assert.equal(await page.locator('.calendar-column').count(), 7);
        assert.equal(await page.locator('.calendar-event').filter({ hasText: publicName }).count(), 1);
        assert.equal(await page.locator('.calendar-event').filter({ hasText: manualName }).count(), 1);
        assert.equal(await page.locator('.calendar-event.badge').count(), 0, 'Event cards must not inherit badge layout');
        for (const event of await page.locator('.calendar-event').all()) {
            const textFits = await event.evaluate((card) =>
                [...card.querySelectorAll('.calendar-event-name, small')].every((node) =>
                    node.scrollWidth <= node.clientWidth + 1 && getComputedStyle(node).whiteSpace !== 'nowrap'));
            assert.equal(textFits, true, 'Event names and services must wrap inside the card');
        }
        assert.equal(new URL(page.url()).searchParams.get('endDate'), nextDate(chosenDate, 2));
        const secondDayHref = await page.locator('.calendar-day').nth(2).getAttribute('href');
        await page.goto(new URL(secondDayHref, base).href);
        assert.equal(new URL(page.url()).searchParams.get('calendarStart'), chosenDate);
        assert.equal(new URL(page.url()).searchParams.get('selectedDate'), nextDate(chosenDate, 2));
        assert.equal(new URL(page.url()).searchParams.get('endDate'), nextDate(chosenDate, 2));
        assert.equal(await page.locator('.calendar-column.is-selected').count(), 1);
        assert.match(await page.getByRole('link', { name: 'Novo agendamento', exact: true }).getAttribute('href'), new RegExp('date=' + nextDate(chosenDate, 2)));
        assert.match(await page.getByRole('link', { name: 'Copiar horários', exact: true }).getAttribute('href'), new RegExp('date=' + nextDate(chosenDate, 2)));
        assert.match(await page.getByRole('link', { name: 'Bloquear horário', exact: true }).getAttribute('href'), new RegExp('date=' + nextDate(chosenDate, 2)));
        const selectedDayHref = await page.locator('.calendar-day').first().getAttribute('href');
        await page.goto(new URL(selectedDayHref, base).href);
        assert.equal(new URL(page.url()).searchParams.get('selectedDate'), chosenDate);
        const filterDetails = page.locator('.calendar-filter-details');
        for (const width of [320, 390, 1440]) {
            await page.setViewportSize({ width, height: width < 500 ? 844 : 960 });
            await noOverflow(page, 'weekly calendar at ' + width + 'px');
            assert.equal(await page.locator('.calendar-column.is-selected').count(), 1);
            assert.equal(await page.locator('.calendar-day').count(), 7);
            assert.equal(await filterDetails.locator('summary').isVisible(), true,
                'Filter disclosure must remain visible at ' + width + 'px');
            if (width <= 700) {
                const chipsFit = await page.locator('.calendar-day').evaluateAll((chips) => chips.every((chip) =>
                    chip.scrollWidth <= chip.clientWidth + 1
                    && chip.querySelector('strong').scrollWidth <= chip.querySelector('strong').clientWidth + 1));
                assert.equal(chipsFit, true, 'Compact day labels must fit without wrapping or clipping');
                const navFits = await page.locator('.calendar-navigation .btn').evaluateAll((buttons) => buttons.every((button) =>
                    getComputedStyle(button).whiteSpace === 'nowrap'
                    && button.scrollWidth <= button.clientWidth + 1));
                assert.equal(navFits, true, 'Week navigation labels must remain unbroken');
            }
            await captureEvidence(page, 'panel-week-' + width);
        }
        for (const width of [320, 390, 1440]) {
            await page.setViewportSize({ width, height: width < 500 ? 844 : 960 });
            assert.equal(await filterDetails.evaluate((details) => details.open), false,
                'Detailed filters should start collapsed at ' + width + 'px');
            await filterDetails.locator('summary').click();
            assert.ok(await filterDetails.locator('[name=endDate]').isVisible());
            assert.equal(await filterDetails.locator('[name=endDate]').inputValue(), nextDate(chosenDate, 2));
            assert.equal(await filterDetails.locator('[name=professionalId]').inputValue(), professionalId);
            assert.ok(await filterDetails.locator('.table-wrap, .empty-state').isVisible());
            await filterDetails.locator('summary').click();
        }
        await page.setViewportSize({ width: 390, height: 844 });
        await filterDetails.locator('summary').click();
        const nextWeekHref = await page.getByRole('link', { name: 'Próxima semana' }).getAttribute('href');
        await page.goto(new URL(nextWeekHref, base).href);
        assert.equal(new URL(page.url()).searchParams.get('calendarStart'), nextDate(chosenDate, 7));
        assert.equal(new URL(page.url()).searchParams.get('startDate'), chosenDate);
        assert.equal(new URL(page.url()).searchParams.get('endDate'), nextDate(chosenDate, 2));
        const previousWeekHref = await page.getByRole('link', { name: 'Semana anterior' }).getAttribute('href');
        await page.goto(new URL(previousWeekHref, base).href);
        assert.equal(new URL(page.url()).searchParams.get('calendarStart'), chosenDate);
        assert.equal(new URL(page.url()).searchParams.get('startDate'), chosenDate);
        const weekEvent = page.locator('.calendar-event').filter({ hasText: publicName }).first();
        await clickNav(page, weekEvent, /\/panel\/appointments\/\d+/);
        await clickNav(page, page.getByRole('link', { name: 'Voltar para o dia' }), /\/panel\?date=/);
        assert.equal(new URL(page.url()).searchParams.get('date'), chosenDate);

        phase = 'copy slot selection';
        await clickNav(page, page.getByRole('link', { name: 'Copiar horários' }), /\/panel\/copy-slots/);
        const filter = page.locator('[data-slot-filter-form]');
        await filter.locator('[name=serviceId]').selectOption(serviceId);
        await clickNav(page, filter.getByRole('button', { name: 'Consultar horários' }), /\/copy-slots\?.*serviceId=/);
        const professionalForm = page.locator('[data-slot-professional-form]');
        await professionalForm.locator('[name=professionalId]').selectOption(professionalId);
        await clickNav(page, professionalForm.getByRole('button', { name: 'Ver horários disponíveis' }), /[?&]professionalId=/);
        await noOverflow(page, phase);
        const choices = page.locator('[data-slot-choice]');
        assert.ok(await choices.count() >= 3);
        for (const closedTime of [times[0], manualTime]) {
            const closedLabel = closedTime.slice(0, 5);
            assert.equal(await page.locator('label').filter({ has: page.locator('[data-slot-choice]') })
                .filter({ hasText: closedLabel }).count(), 0, 'Booked time must not be offered: ' + closedLabel);
        }
        const preview = page.locator('[data-copy-preview]');
        await choices.nth(0).check();
        assert.match(await preview.inputValue(), /Opa!.*Atendimento Rápido/);
        await choices.nth(1).check();
        await choices.nth(2).check();
        assert.match(await page.locator('[data-copy-status]').innerText(), /3 de 3/);
        if (await choices.count() > 3) assert.equal(await choices.nth(3).isDisabled(), true);
        const copy = page.locator('[data-copy-button]');
        assert.equal(await copy.isEnabled(), true);
        await copy.click();
        await page.waitForFunction(() =>
            /Horários copiados|Copie manualmente/.test(document.querySelector('[data-copy-status]').textContent));
        assert.ok(!(await preview.inputValue()).includes(contact));
        await filter.locator('[name=date]').fill(nextDate(chosenDate, 1));
        assert.equal(await preview.inputValue(), '');
        assert.equal(await copy.isDisabled(), true);
        assert.equal(await page.locator('[data-slot-choice]:checked').count(), 0);
        phase = 'Pix placeholder after approval';
        if (receiptStatus === 'Pendente') {
            const management = new URL('/panel/appointments', base);
            management.searchParams.set('startDate', chosenDate);
            management.searchParams.set('endDate', chosenDate);
            await page.goto(management.href);
            const row = page.locator('tr').filter({ hasText: publicName });
            const approve = row.locator('form[action$="/approve"]').getByRole('button');
            const [approved] = await Promise.all([
                page.waitForResponse((response) => response.request().method() === 'POST'
                    && new URL(response.url()).pathname.endsWith('/approve')),
                approve.click()
            ]);
            assert.equal(approved.status(), 302);
            await page.goto(receiptUrl);
            assert.equal((await page.locator('.status-label').innerText()).trim(), 'Confirmado');
            assert.equal(await page.getByRole('button', { name: 'Pagar agora com Pix' }).isDisabled(), true);
            assert.ok(await page.getByText('Você pode pagar na barbearia no dia do atendimento.').isVisible());
            await noOverflow(page, phase);
        }
        phase = 'time block with blank optional fields';
        const selectedSlots = new URL(slotsUrl);
        selectedSlots.searchParams.set('date', chosenDate);
        selectedSlots.hash = 'horarios-disponiveis';
        const stale = await context.newPage();
        const blockStart = times[2].slice(0, 5);
        const blockEndDate = new Date(chosenDate + 'T' + blockStart + ':00Z');
        blockEndDate.setUTCMinutes(blockEndDate.getUTCMinutes() + 30);
        const blockEnd = blockEndDate.toISOString().slice(0, 16);
        await stale.goto(selectedSlots.href);
        await clickNav(stale, stale.getByRole('link', { name: new RegExp('^Escolher horário ' + blockStart + ' até ') }), /\/dados\?/);
        await stale.locator('#customer-name').fill('Cliente bloqueio ' + suffix);
        await stale.locator('#customer-phone').fill(contact);
        await clickNav(stale, stale.getByRole('button', { name: 'Revisar agendamento' }), /\/revisar$/);
        await reviewNonce(stale);
        const daily = new URL('/panel', base);
        daily.searchParams.set('date', chosenDate);
        await page.goto(daily.href);
        await clickNav(page, page.getByRole('link', { name: 'Bloquear horário' }), /\/panel\/time-blocks/);
        const blockForm = page.locator('form.admin-form');
        assert.equal(await blockForm.isVisible(), true, 'The button must open the form directly');
        assert.ok((await blockForm.locator('[name=startAt]').inputValue()).startsWith(chosenDate));
        assert.ok((await blockForm.locator('[name=endAt]').inputValue()).startsWith(chosenDate));
        await noOverflow(page, phase);
        const title = 'Bloqueio de teste ' + suffix;
        const start = chosenDate + 'T' + blockStart;
        await blockForm.locator('[name=title]').fill(title);
        await blockForm.locator('[name=startAt]').fill(start);
        await blockForm.locator('[name=endAt]').fill(start);
        await blockForm.getByRole('button', { name: 'Criar bloqueio' }).click();
        await page.getByRole('alert').filter({ hasText: 'Verifique os horários do bloqueio e tente novamente.' }).waitFor();
        assert.equal(await blockForm.locator('[name=title]').inputValue(), title);
        assert.equal(await blockForm.locator('[name=startAt]').inputValue(), start);
        assert.equal(await blockForm.locator('[name=endAt]').inputValue(), start);
        await blockForm.locator('[name=endAt]').fill(blockEnd);
        assert.equal(await blockForm.locator('[name=professionalId]').inputValue(), '');
        assert.equal(await blockForm.locator('[name=reason]').inputValue(), '');
        const [saved] = await Promise.all([
            page.waitForResponse((res) => res.request().method() === 'POST'
                && new URL(res.url()).pathname === '/panel/time-blocks'),
            blockForm.getByRole('button', { name: 'Criar bloqueio' }).click()
        ]);
        assert.equal(saved.status(), 302);
        await page.getByText('Bloqueio criado com sucesso.').waitFor();
        assert.equal(new URL(page.url()).searchParams.get('date'), chosenDate);
        const blockRow = page.getByRole('row').filter({ hasText: title });
        assert.match(await blockRow.innerText(), /Todos.*Ativo/s);

        phase = 'time block rejects stale public confirmation';
        await page.goto(selectedSlots.href);
        for (const width of [320, 390, 1440]) {
            await page.setViewportSize({ width, height: width < 500 ? 844 : 960 });
            await page.reload({ waitUntil: 'load' });
            await assertSlotsInView(page);
            await noOverflow(page, 'occupied public day at ' + width + 'px');
            const disclosure = page.locator('.unavailable-slots');
            assert.equal(await disclosure.count(), 1);
            assert.equal(await disclosure.evaluate(node => node.open), false, 'Unavailable slots start collapsed');
            assert.ok(await page.locator('a.slot.available').count() > 0);
            const availableBefore = await page.locator('a.slot.available').count();
            for (const unavailable of [times[0], manualTime, times[2]]) {
                const label = unavailable.slice(0, 5);
                assert.equal(await page.getByRole('link', { name: new RegExp('^Escolher horário ' + label + ' até ') }).count(), 0);
            }
            await captureVisibleSlots(page, 'public-occupied-first-' + width);
            await disclosure.locator('summary').click();
            assert.equal(await disclosure.evaluate(node => node.open), true);
            assert.equal(await disclosure.locator('a').count(), 0, 'Unavailable intervals never have booking links');
            assert.ok(await disclosure.locator('.slot.off').count() >= 3);
            assert.equal(await page.locator('a.slot.available').count(), availableBefore);
            assert.ok(await disclosure.getByRole('group', {
                name: new RegExp('^Horário ' + blockStart + ' até .*: Horário bloqueado pelo estabelecimento$')
            }).isVisible());
            await noOverflow(page, 'occupied public disclosure at ' + width + 'px');
            await captureEvidence(page, 'public-occupied-disclosure-' + width);
        }
        await page.setViewportSize({ width: 390, height: 844 });
        await publicNoJs.reload({ waitUntil: 'load' });
        const noJsUnavailable = publicNoJs.locator('.unavailable-slots');
        assert.equal(await noJsUnavailable.count(), 1);
        await noJsUnavailable.locator('summary').click();
        assert.ok(await noJsUnavailable.locator('.slot.off').first().isVisible(), 'Native unavailable disclosure works without JavaScript');
        assert.equal(await noJsUnavailable.locator('a').count(), 0);
        await publicNoJsContext.close();
        const [rejected] = await Promise.all([
            stale.waitForResponse((res) => res.request().method() === 'POST'
                && new URL(res.url()).pathname.endsWith('/confirmar')),
            stale.getByRole('button', { name: 'Confirmar agendamento' }).click()
        ]);
        assert.equal(rejected.status(), 400);
        await stale.getByRole('alert').filter({ hasText: 'Esse horário não está disponível para este serviço.' }).waitFor();
        assert.equal(await stale.locator('#customer-name').inputValue(), 'Cliente bloqueio ' + suffix);
        await stale.close();
        phase = 'time block rejects manual booking';
        await page.goto(daily.href);
        await clickNav(page, page.getByRole('link', { name: 'Novo agendamento' }), /\/panel\/appointments\/new/);
        const blockedManual = page.locator('form.admin-form');
        await blockedManual.locator('[name=customerName]').fill('Balcão bloqueado ' + suffix);
        await blockedManual.locator('[name=customerPhone]').fill(contact);
        await blockedManual.locator('[name=serviceId]').selectOption(serviceId);
        await blockedManual.locator('[name=professionalId]').selectOption(professionalId);
        await blockedManual.locator('[name=time]').fill(blockStart);
        await blockedManual.getByRole('button', { name: 'Confirmar agendamento' }).click();
        await page.getByRole('alert').filter({ hasText: 'Esse horário não está disponível para este serviço.' }).waitFor();

        phase = 'time block crosses midnight';
        await page.goto(daily.href);
        await clickNav(page, page.getByRole('link', { name: 'Bloquear horário' }), /\/panel\/time-blocks/);
        const midnightTitle = 'Bloqueio de virada ' + suffix;
        await blockForm.locator('[name=title]').fill(midnightTitle);
        await blockForm.locator('[name=startAt]').fill(nextDate(chosenDate, -1) + 'T23:30');
        await blockForm.locator('[name=endAt]').fill(chosenDate + 'T00:30');
        await blockForm.getByRole('button', { name: 'Criar bloqueio' }).click();
        await page.getByText('Bloqueio criado com sucesso.').waitFor();
        const filtered = new URL('/panel/time-blocks', base);
        filtered.searchParams.set('date', chosenDate);
        await page.goto(filtered.href);
        assert.ok(await page.getByRole('row').filter({ hasText: midnightTitle }).isVisible());
        // Catalog form regressions: only synthetic fixtures, archived after testing.
        phase = 'catalog create and edit service/professional';
        const serviceName = 'Serviço cadastro smoke ' + suffix;
        const personName = 'Profissional cadastro smoke ' + suffix;
        await page.goto(new URL('/panel/services', base).href);
        await page.getByRole('button', { name: 'Novo serviço', exact: true }).click();
        const serviceForm = page.locator('#newService form.admin-form');
        await serviceForm.locator('[name=name]').fill(serviceName);
        await serviceForm.locator('[name=durationMinutes]').fill('30');
        await serviceForm.locator('[name=price]').fill('60.00');
        assert.equal(await serviceForm.locator('[name=active]').count(), 0);
        await serviceForm.getByRole('button', { name: 'Salvar serviço' }).click();
        await page.getByText('Serviço salvo com sucesso.', { exact: true }).waitFor();
        const createdServiceRow = page.getByRole('row').filter({ hasText: serviceName });
        assert.ok(await createdServiceRow.getByRole('button', { name: 'Arquivar', exact: true }).isVisible());
        const serviceEditId = await createdServiceRow.getByRole('button', { name: 'Editar', exact: true }).getAttribute('data-modal-open');
        const syntheticServiceId = serviceEditId.replace('editService', '');
        assert.match(syntheticServiceId, /^\d+$/);

        await page.goto(new URL('/panel/professionals', base).href);
        await page.getByRole('button', { name: 'Novo profissional', exact: true }).click();
        const professionalFormNew = page.locator('#newProfessional form.admin-form');
        await professionalFormNew.locator('[name=name]').fill(personName);
        await professionalFormNew.locator('[name=serviceIds][value="' + syntheticServiceId + '"]').check();
        assert.equal(await professionalFormNew.locator('[name=active]').count(), 0);
        await professionalFormNew.getByRole('button', { name: 'Salvar profissional' }).click();
        await page.getByText('Profissional salvo com sucesso.', { exact: true }).waitFor();
        const createdProfessionalRow = page.getByRole('row').filter({ hasText: personName });
        assert.ok(await createdProfessionalRow.getByRole('button', { name: 'Arquivar', exact: true }).isVisible());
        const professionalEdit = createdProfessionalRow.getByRole('button', { name: 'Editar', exact: true });
        const professionalEditId = await professionalEdit.getAttribute('data-modal-open');
        await professionalEdit.click();
        const pEditForm = page.locator('#' + professionalEditId + ' form.admin-form');
        await pEditForm.locator('[name=active]').uncheck();
        await pEditForm.getByRole('button', { name: 'Salvar alterações' }).click();
        await page.getByText('Profissional atualizado com sucesso.', { exact: true }).waitFor();
        assert.ok(await createdProfessionalRow.getByRole('button', { name: 'Reativar', exact: true }).isVisible());

        await page.goto(new URL('/panel/services', base).href);
        await createdServiceRow.getByRole('button', { name: 'Editar', exact: true }).click();
        const sEditForm = page.locator('#' + serviceEditId + ' form.admin-form');
        await sEditForm.locator('[name=active]').uncheck();
        await sEditForm.getByRole('button', { name: 'Salvar alterações' }).click();
        await page.getByText('Serviço atualizado com sucesso.', { exact: true }).waitFor();
        assert.ok(await createdServiceRow.getByRole('button', { name: 'Reativar', exact: true }).isVisible());
        await noOverflow(page, phase);
        console.log('Pilot mobile smoke passed: public slots 320/390/1440, public edit/receipt, daily detail, manual booking, copy slots, time blocks and disabled Pix.');
    } catch (error) {
        if (page && process.env.SMOKE_ARTIFACT_DIR) {
            try {
                await fs.mkdir(process.env.SMOKE_ARTIFACT_DIR, { recursive: true });
                await page.screenshot({ path: path.join(process.env.SMOKE_ARTIFACT_DIR, 'pilot-mobile-error.png') });
            } catch (artifactError) {
                console.error('Could not save screenshot:', artifactError.message);
            }
        }
        throw new Error('Pilot mobile smoke failed at ' + phase + ': ' + error.message);
    } finally {
        await browser.close();
    }
}

run().catch((error) => {
    console.error(error.message);
    process.exitCode = 1;
});
