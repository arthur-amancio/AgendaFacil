"use strict";

const filters = document.querySelector("[data-slot-filter-form]");
const professionalForm = document.querySelector("[data-slot-professional-form]");
const queryStatus = document.querySelector("[data-slot-query-status]");
const panel = document.querySelector("[data-copy-slots]");
const professionalSelect = professionalForm?.elements.namedItem("professionalId");
const professionalSubmit = professionalForm?.querySelector("button[type=submit]");
let filtersChanged = false;
let professionalChanged = false;
let clearOldResults = () => {};

function refreshQueryState() {
    if (filters && professionalForm) {
        filtersChanged ||= ["date", "serviceId"].some((name) =>
            filters.elements.namedItem(name).value !== professionalForm.elements.namedItem(name).value);
    }
    if (panel && professionalSelect) {
        professionalChanged ||= professionalSelect.value !== panel.dataset.professionalId;
    }
    let message = "";
    if (filtersChanged) {
        professionalSelect.disabled = true;
        professionalSubmit.disabled = true;
        message = "Use Consultar horários para atualizar a data e o serviço antes de escolher o profissional.";
    } else if (professionalChanged) {
        message = "Use Ver horários disponíveis para consultar o profissional selecionado.";
    }
    if (message) {
        if (queryStatus.textContent !== message) queryStatus.textContent = message;
        clearOldResults(message);
    }
    return filtersChanged || professionalChanged;
}

if (panel) {
    const choices = Array.from(panel.querySelectorAll("[data-slot-choice]"));
    const controls = panel.querySelector("[data-copy-controls]");
    const preview = panel.querySelector("[data-copy-preview]");
    const copy = panel.querySelector("[data-copy-button]");
    const status = panel.querySelector("[data-copy-status]");
    const max = 3;

    clearOldResults = (message) => {
        for (const choice of choices) {
            choice.checked = false;
            choice.disabled = true;
        }
        preview.value = "";
        copy.disabled = true;
        if (status.textContent !== message) status.textContent = message;
    };

    function showMessage() {
        if (refreshQueryState()) return;
        const selected = choices.filter((choice) => choice.checked);
        choices.forEach((choice) => {
            choice.disabled = !choice.checked && selected.length >= max;
        });

        if (!selected.length) {
            preview.value = "";
            copy.disabled = true;
            status.textContent = "Nenhum horário selecionado.";
            return;
        }

        const times = selected.map((choice) => choice.value);
        const joined = times.length === 1 ? times[0] : times.slice(0, -1).join(", ") + " e " + times.at(-1);
        const prompt = times.length === 1 ? "Esse horário funciona pra você?" : "Qual desses funciona melhor pra você?";
        preview.value = "Opa! Para " + panel.dataset.bookingDate + ", tenho " + joined
            + " para " + panel.dataset.service + ". " + prompt + " Me fala que eu confirmo por aqui.";
        copy.disabled = false;
        status.textContent = selected.length + " de " + max + " horários selecionados.";
    }

    choices.forEach((choice) => choice.addEventListener("change", showMessage));
    copy.addEventListener("click", async () => {
        if (refreshQueryState() || !preview.value) return;
        try {
            await navigator.clipboard.writeText(preview.value);
            if (!refreshQueryState()) status.textContent = "Horários copiados! Agora é só colar no WhatsApp.";
        } catch {
            if (refreshQueryState()) return;
            preview.focus();
            preview.select();
            preview.setSelectionRange(0, preview.value.length);
            status.textContent = "O navegador não copiou automaticamente. Copie manualmente o texto selecionado.";
        }
    });

    controls.hidden = false;
    showMessage();
}

for (const eventName of ["input", "change"]) {
    filters?.addEventListener(eventName, refreshQueryState);
    professionalForm?.addEventListener(eventName, refreshQueryState);
}
professionalForm?.addEventListener("submit", (event) => {
    refreshQueryState();
    if (filtersChanged) event.preventDefault();
});
window.addEventListener("pageshow", refreshQueryState);
refreshQueryState();
