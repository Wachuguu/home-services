{{flutter_js}}
{{flutter_build_config}}

// Everything comes from our own address, nothing from Google.
_flutter.loader.load({
  config: { canvasKitBaseUrl: 'canvaskit/', fontFallbackBaseUrl: 'fonts/' },
});
