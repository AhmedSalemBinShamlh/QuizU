import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:quizu/main.dart';
import 'package:quizu/component/action_button.dart';
import 'package:quizu/screens/login_pages/phone_page.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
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
