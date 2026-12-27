import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../lib/licensing.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:quizu/main.dart';
import 'package:quizu/component/action_button.dart';
import 'package:quizu/screens/login_pages/phone_page.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('io.owner.licensing/v2');
  setUp(() {
    channel.setMockMethodCallHandler((call) async => true);
  });
  tearDown(() => channel.setMockMethodCallHandler(null));

  TestWidgetsFlutterBinding.ensureInitialized();
  test('native denial prevents protected operations', () async {
    channel.setMockMethodCallHandler((call) async => false);
    expect(await licenseValid(), isFalse);
    await expectLater(requireLicense(), throwsStateError);
    channel.setMockMethodCallHandler(null);
    expect(await licenseValid(), isFalse);
  });
  testWidgets('logged-out app starts at existing phone login', (tester) async {
    SharedPreferences.setMockInitialValues({});
    sharedPref = await SharedPreferences.getInstance();
    await tester.pumpWidget(QuizUApp());
    await tester.pump();
    expect(find.byType(PhoneNumberScreen), findsOneWidget);
    expect(find.text('QuizU'), findsOneWidget);
    expect(find.text('Start'), findsOneWidget);
    await tester.pumpWidget(const SizedBox.shrink());
  });
  testWidgets('actual action button invokes supplied local action', (tester) async {
    int count = 0;
    await tester.pumpWidget(MaterialApp(home: Scaffold(body:
      ActionButton(label:'Start', onPressed: () { count++; }))));
    await tester.tap(find.text('Start'));
    expect(count, 1);
  });
}
