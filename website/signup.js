/* The email forms: sent in place, without leaving the page. Without this script they still work as plain forms. */
{
  for (const form of document.querySelectorAll('.signup')) {
    const button = form.querySelector('button'), note = form.nextElementSibling, field = form.elements.email;
    form.addEventListener('submit', async e => {
      e.preventDefault(); if (button.disabled) return; button.disabled = true;
      let r; const stop = new AbortController(), timer = setTimeout(() => stop.abort(), 12000);
      try { r = await (await fetch(form.action, { method: 'POST', headers: { accept: 'application/json' }, body: new URLSearchParams(new FormData(form)), signal: stop.signal })).json(); }
      catch { r = { ok: false, text: 'That didn’t go through. Please try again.' }; }
      clearTimeout(timer); button.disabled = false;
      note.textContent = (r && typeof r.text === 'string' && r.text) ? r.text : 'That didn’t go through. Please try again.';
      note.classList.toggle('wrong', !(r && r.ok));
      if (r && r.ok) { form.classList.add('done'); field.value = ''; field.blur(); } else field.focus();
    });
  }
  const jump = document.querySelector('header a.small'), first = document.querySelector('#email');
  if (jump && first) jump.addEventListener('click', e => {
    e.preventDefault(); scrollTo(0, 0);
    if (!first.closest('.signup.done')) first.focus({ preventScroll: true });
  });
}
