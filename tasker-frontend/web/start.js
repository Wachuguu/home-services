// Takes the first page away once the app is drawn, then keeps the app for offline use.
window.addEventListener('flutter-first-frame', function () {
  var first = document.getElementById('first');
  if (first) first.remove();
  if ('serviceWorker' in navigator && window.isSecureContext) {
    navigator.serviceWorker.register('sw.js').catch(function () { /* works online without it */ });
  }
});
