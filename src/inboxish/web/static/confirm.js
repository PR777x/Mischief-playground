// Ask before a form marked class="confirm" does something hard to undo.
document.querySelectorAll("form.confirm").forEach(function (f) {
  f.addEventListener("submit", function (e) {
    if (!window.confirm(f.dataset.confirm)) e.preventDefault();
  });
});
