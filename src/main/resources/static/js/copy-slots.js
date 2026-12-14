"use strict";

const panel = document.querySelector("[data-copy-slots]");
if (panel) {
    const choices = Array.from(panel.querySelectorAll("[data-slot-choice]"));
    const controls = panel.querySelector("[data-copy-controls]");
    const preview = panel.querySelector("[data-copy-preview]");
    const copy = panel.querySelector("[data-copy-button]");
    const status = panel.querySelector("[data-copy-status]");
    const max = 3;

    function showMessage() {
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
        if (!preview.value) return;
        try {
            await navigator.clipboard.writeText(preview.value);
            status.textContent = "Horários copiados! Agora é só colar no WhatsApp.";
        } catch {
            preview.focus();
            preview.select();
            preview.setSelectionRange(0, preview.value.length);
            status.textContent = "O navegador não copiou automaticamente. Copie manualmente o texto selecionado.";
        }
    });

    controls.hidden = false;
    showMessage();
}
