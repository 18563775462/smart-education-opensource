import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';

class MobileSessionController extends Notifier<User?> {
  @override
  User? build() => null;

  void setUser(User? user) => state = user;
}

final mobileSessionProvider = NotifierProvider<MobileSessionController, User?>(
  MobileSessionController.new,
);

class SelectedChildController extends Notifier<int?> {
  @override
  int? build() => null;

  void select(int? studentId) => state = studentId;
}

final selectedChildProvider = NotifierProvider<SelectedChildController, int?>(
  SelectedChildController.new,
);
