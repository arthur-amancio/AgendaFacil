// Only format complete, unmasked digit sequences on blur; never interfere with typing or paste.
const phone = document.getElementById('customer-phone');
phone?.addEventListener('blur', () => {
    const value = phone.value;
    if (!/^(?:[0-9]{10,11}|55[0-9]{11})$/.test(value)) return;
    const countryCode = value.length === 13;
    const national = countryCode ? value.slice(2) : value;
    phone.value = (countryCode ? '+55 ' : '') + '(' + national.slice(0, 2) + ') ' +
        national.slice(2, -4) + '-' + national.slice(-4);
});
