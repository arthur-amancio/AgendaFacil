'use strict';

const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const path = require('node:path');
const { chromium } = require('playwright');

const base = new URL(process.env.SMOKE_BASE_URL);
const email = process.env.SMOKE_USER_EMAIL;
const password = process.env.SMOKE_USER_PASSWORD;
assert.ok(['localhost', '127.0.0.1', '[::1]'].includes(base.hostname),
    'Calendar grid smoke must use disposable localhost only');
assert.equal(email, 'admin@demo.local');

function nextDate(iso, days) {
    const date = new Date(iso + 'T12:00:00Z');
    date.setUTCDate(date.getUTCDate() + days);
    return date.toISOString().slice(0, 10);
}

function capture(page, name) {
    if (!process.env.SMOKE_ARTIFACT_DIR) return Promise.resolve();
    return fs.mkdir(process.env.SMOKE_ARTIFACT_DIR, { recursive: true })
        .then(() => page.screenshot({
            path: path.join(process.env.SMOKE_ARTIFACT_DIR, name + '.png'),
            fullPage: true
        }));
}

async function noOverflow(page, label) {
    await page.evaluate(() => document.fonts.ready);
    const box = await page.evaluate(() => ({
        width: document.documentElement.clientWidth,
        scroll: Math.max(document.documentElement.scrollWidth, document.body.scrollWidth)
    }));
    assert.ok(box.scroll <= box.width + 1,
        label + ': horizontal overflow (' + box.scroll + 'px vs ' + box.width + 'px)');
}

async function slotsFor(page, slotsUrl, date) {
    const url = new URL(slotsUrl);
    url.searchParams.set('date', date);
    await page.goto(url.href);
    return page.locator('a.slot.available').evaluateAll((links) => links.map((link) => {
        const start = new URL(link.href).searchParams.get('time').slice(0, 5);
        const endText = link.querySelector('span').textContent;
        const end = endText.match(/\d{2}:\d{2}/)[0];
        return { start, end };
    }));
}

function nonOverlapping(slots, count) {
    const picked = [];
    for (const slot of slots) {
        if (picked.length === 0 || slot.start >= picked[picked.length - 1].end) picked.push(slot);
        if (picked.length === count) break;
    }
    return picked.length === count ? picked : null;
}

async function run() {
    const browser = await chromium.launch();
    try {
        const context = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
        await context.route('**/*', (route) => {
            if (new URL(route.request().url()).origin === base.origin) return route.continue();
            return route.abort();
        });
        const page = await context.newPage();
        page.setDefaultTimeout(15000);
        await page.goto(new URL('/login', base).href);
        await page.locator('[name=email]').fill(email);
        await page.locator('[name=password]').fill(password);
        await page.getByRole('button', { name: 'Entrar', exact: true }).click();
        await page.waitForURL(/\/panel(?:\?|$)/);

        await page.goto(new URL('/agenda/agenda-demo', base).href);
        const service = page.locator('.service-choice').filter({ hasText: 'Atendimento Rápido' });
        assert.equal(await service.count(), 1, 'Demo must expose the quick service');
        const serviceId = new URL(await service.getAttribute('href'), base).pathname.match(/servicos\/(\d+)/)[1];
        await service.click();
        await page.waitForURL(/\/horarios(?:\?|$)/);
        const slotsUrl = page.url();
        const professionalId = new URL(slotsUrl).pathname.match(/profissionais\/(\d+)/)[1];
        // The customer-facing field is DD/MM/AAAA; use the server's canonical ISO quick-date.
        const firstDate = await page.locator('.quick-date.is-today').getAttribute('data-quick-date');
        assert.match(firstDate, /^\d{4}-\d{2}-\d{2}$/);
        const [year, month, day] = firstDate.split('-');
        assert.equal(await page.locator('#booking-date').inputValue(), day + '/' + month + '/' + year);

        // Find a future seven-day window with enough real manual-booking starts.
        // Keep the fixture on the disposable database and use the service's actual slots/durations.
        const days = [];
        for (let offset = 14; offset < 84; offset++) {
            days.push(await slotsFor(page, slotsUrl, nextDate(firstDate, offset)));
        }
        let calendarStart;
        let weekBookings;
        for (let index = 0; index <= days.length - 7; index++) {
            const firstDayTimes = nonOverlapping(days[index], 14);
            const nextDays = days.slice(index + 1, index + 7);
            if (!firstDayTimes || nextDays.some((items) => !nonOverlapping(items, 2))) continue;
            calendarStart = nextDate(firstDate, index + 14);
            weekBookings = [firstDayTimes, ...nextDays.map((items) => nonOverlapping(items, 2))];
            break;
        }
        assert.ok(calendarStart, 'Demo calendar must have a future week with 14 starts on the first day and two on each other day');

        let sequence = 0;
        for (let day = 0; day < weekBookings.length; day++) {
            for (const time of weekBookings[day]) {
                sequence++;
                const date = nextDate(calendarStart, day);
                await page.goto(new URL('/panel/appointments/new?date=' + date, base).href);
                const form = page.locator('form.admin-form');
                await form.locator('[name=customerName]').fill('Cliente grade densa ' + sequence);
                await form.locator('[name=customerPhone]').fill('1199' + String(1000000 + sequence).slice(-7));
                await form.locator('[name=serviceId]').selectOption(serviceId);
                await form.locator('[name=professionalId]').selectOption(professionalId);
                await form.locator('[name=date]').fill(date);
                await form.locator('[name=time]').fill(time.start);
                await form.getByRole('button', { name: 'Confirmar agendamento' }).click();
                await page.waitForURL(new RegExp('/panel\\?date=' + date));
                assert.equal(new URL(page.url()).searchParams.get('date'), date);
            }
        }
        assert.equal(sequence, 26, 'The synthetic grid must contain 26 actual manual appointments');

        const calendar = new URL('/panel/agenda', base);
        calendar.searchParams.set('calendarStart', calendarStart);
        calendar.searchParams.set('selectedDate', calendarStart);
        await page.goto(calendar.href);
        assert.equal(await page.locator('.calendar-grid-event').count(), 26);
        assert.equal(await page.locator('.calendar-grid-event').evaluateAll((events, expectedDate) =>
            events.filter((event) => new URL(event.href).searchParams.get('date') === expectedDate).length, calendarStart), 14);

        for (const width of [320, 390, 1440]) {
            await page.setViewportSize({ width, height: width < 500 ? 844 : 960 });
            await noOverflow(page, 'dense weekly calendar at ' + width + 'px');
            if (width > 700) {
                assert.equal(await page.locator('.calendar-grid-event:visible').count(), 26);
                const rows = await page.locator('.calendar-timegrid-table tbody tr').evaluateAll((trs) =>
                    trs.filter((tr) => tr.querySelector('.calendar-timegrid-axis[scope=row]')).map((tr) => ({
                        time: tr.querySelector('.calendar-timegrid-axis[scope=row]').textContent.trim(),
                        cells: [...tr.querySelectorAll('td')].length
                    })));
                assert.ok(rows.length >= 14, 'Shared time axis should include all observed start times');
                assert.ok(rows.every((row) => row.cells === 7), 'Every aligned time row must contain seven day columns');
                const cardsFit = await page.locator('.calendar-grid-event').evaluateAll((cards) => cards.every((card) =>
                    [...card.querySelectorAll('.calendar-grid-event-name,small')].every((item) =>
                        item.scrollWidth <= item.clientWidth + 1 && getComputedStyle(item).whiteSpace !== 'nowrap')));
                assert.equal(cardsFit, true, 'Dense calendar card names and services must fit their day columns');
            } else {
                assert.equal(await page.locator('.calendar-column.is-selected .calendar-event').count(), 14);
            }
            await capture(page, 'panel-week-dense-' + width);
        }
        console.log('Dense panel calendar smoke passed: 26 manual synthetic appointments, 14 on selected day, 320/390/1440.');
        await context.close();
    } finally {
        await browser.close();
    }
}

run().catch((error) => {
    console.error('Dense panel calendar smoke failed: ' + error.message);
    process.exitCode = 1;
});
