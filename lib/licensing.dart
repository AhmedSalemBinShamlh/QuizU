import 'package:flutter/services.dart';

const _license = MethodChannel('io.owner.licensing/v2');
Future<bool> licenseValid() async {
  try { return await _license.invokeMethod<bool>('valid') == true; }
  on PlatformException { return false; }
  on MissingPluginException { return false; }
}
Future<void> requireLicense() async {
  if (!await licenseValid()) throw StateError('Owner activation required');
}
