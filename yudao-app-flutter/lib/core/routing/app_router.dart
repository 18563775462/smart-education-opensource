import 'package:go_router/go_router.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/features/home/user_home.dart';
import 'package:yudao_smart_education_app/features/legal/legal_documents.dart';
import 'package:yudao_smart_education_app/features/legal/screens/legal_document_screen.dart';
import 'package:yudao_smart_education_app/screens/login_screen.dart';
import 'package:yudao_smart_education_app/screens/splash_screen.dart';

String homeRouteFor(User user) => switch (user.role) {
  UserRole.student => '/student',
  UserRole.parent => '/parent',
  UserRole.teacher => '/teacher',
  UserRole.unsupported => '/unsupported',
};

final appRouter = GoRouter(
  initialLocation: '/splash',
  redirect: (context, state) {
    const protected = <String, UserRole>{
      '/student': UserRole.student,
      '/parent': UserRole.parent,
      '/teacher': UserRole.teacher,
      '/unsupported': UserRole.unsupported,
    };
    final expectedRole = protected[state.matchedLocation];
    if (expectedRole != null && state.extra is! User) {
      return '/splash';
    }
    if (expectedRole != null && state.extra is User) {
      final user = state.extra! as User;
      if (user.role != expectedRole) return homeRouteFor(user);
    }
    return null;
  },
  routes: <RouteBase>[
    GoRoute(path: '/splash', builder: (context, state) => const SplashScreen()),
    GoRoute(path: '/login', builder: (context, state) => const LoginScreen()),
    GoRoute(
      path: '/legal/privacy',
      builder: (context, state) =>
          const LegalDocumentScreen(document: privacyPolicy),
    ),
    GoRoute(
      path: '/legal/terms',
      builder: (context, state) =>
          const LegalDocumentScreen(document: userAgreement),
    ),
    for (final path in const <String>[
      '/student',
      '/parent',
      '/teacher',
      '/unsupported',
    ])
      GoRoute(
        path: path,
        builder: (context, state) => buildUserHome(state.extra! as User),
      ),
  ],
);
