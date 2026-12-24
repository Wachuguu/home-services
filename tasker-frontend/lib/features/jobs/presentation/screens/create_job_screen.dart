import 'dart:convert';
import 'dart:math';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:geolocator/geolocator.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../shared/widgets/app_scaffold.dart';
import '../../../../shared/widgets/gradient_app_bar.dart';
import '../../../../shared/widgets/try_again.dart';
import '../../../auth/data/datasources/auth_remote_ds.dart';
import '../../../auth/presentation/widgets/code_dialog.dart';
import '../../../auth/presentation/widgets/gradient_button.dart';
import '../../../categories/domain/models/service_category.dart';
import '../../../categories/presentation/controllers/category_controller.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';

/// The client describes the job (BOOK-01). What is asked depends on the service: a size, hours, or its own questions.
class CreateJobScreen extends ConsumerStatefulWidget {
  final String categoryId;
  const CreateJobScreen({super.key, required this.categoryId});

  @override
  ConsumerState<CreateJobScreen> createState() => _CreateJobScreenState();
}

class _CreateJobScreenState extends ConsumerState<CreateJobScreen> {
  final _form = GlobalKey<FormState>();
  final _estate = TextEditingController();
  final _landmark = TextEditingController();
  final _details = TextEditingController();
  final Map<int, String> _answers = {};
  int? _size;
  int _hours = 3;
  DateTime? _startsAt;
  bool _busy = false;

  /// Null while we are still asking the phone. A failed or refused location is never replaced by an invented one.
  bool? _hasPlace;
  double? _latitude, _longitude;
  List<({int id, String name})> _areas = [];
  int? _area;

  /// The key belongs to exactly this request. If the same request is sent again, the server gives the first job back.
  String _key = '';
  String _sent = '';

  @override
  void initState() {
    super.initState();
    _findPlace();
  }

  @override
  void dispose() {
    _estate.dispose();
    _landmark.dispose();
    _details.dispose();
    super.dispose();
  }

  Future<void> _findPlace() async {
    try {
      var allowed = await Geolocator.checkPermission();
      if (allowed == LocationPermission.denied) allowed = await Geolocator.requestPermission();
      if (allowed != LocationPermission.always && allowed != LocationPermission.whileInUse) throw 'not allowed';
      final place = await Geolocator.getCurrentPosition(
          locationSettings: const LocationSettings(accuracy: LocationAccuracy.high, timeLimit: Duration(seconds: 15)));
      if (!mounted || _hasPlace != null) return; // an area was chosen in the meantime
      setState(() {
        _latitude = place.latitude;
        _longitude = place.longitude;
        _hasPlace = true;
      });
    } catch (_) {
      if (mounted && _hasPlace == null) await _useArea();
    }
  }

  /// Without a location, or when booking for another place, the client picks an area we serve.
  Future<void> _useArea() async {
    setState(() {
      _latitude = _longitude = null;
      _hasPlace = false;
    });
    try {
      final areas = await ref.read(jobRemoteDsProvider).areas();
      if (!mounted) return;
      setState(() {
        _areas = areas;
        if (areas.length == 1) _area = areas.single.id;
      });
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    }
  }

  Future<void> _pickTime() async {
    final today = DateTime.now().toUtc().add(const Duration(hours: 3));
    final day = await showDatePicker(
        context: context, firstDate: today, lastDate: today.add(const Duration(days: 89)), initialDate: today.add(const Duration(days: 1)));
    if (day == null || !mounted) return;
    final time = await showTimePicker(context: context, initialTime: const TimeOfDay(hour: 9, minute: 0));
    if (time != null && mounted) setState(() => _startsAt = fromKenya(day, time));
  }

  Future<void> _send(ServiceCategory service) async {
    if (!_form.currentState!.validate()) return;
    final missing = service.pricingType == 'FIXED' && _size == null
        ? 'Choose the size of your home.'
        : _startsAt == null
            ? 'Choose a day and time.'
            : _latitude == null && _area == null
                ? 'Choose your area.'
                : null;
    if (missing != null) return showMessage(context, missing);

    setState(() => _busy = true);
    try {
      final job = await _request({
        'serviceId': int.parse(service.id),
        if (service.pricingType == 'FIXED') 'sizeId': _size,
        if (service.pricingType == 'HOURLY') 'hours': _hours,
        if (_latitude != null) ...{'latitude': _latitude, 'longitude': _longitude} else 'areaId': _area,
        'estate': _estate.text.trim(),
        'landmark': _landmark.text.trim(),
        'description': _details.text.trim(),
        'startsAt': _startsAt!.toIso8601String(),
        'answers': [for (final a in _answers.entries) {'questionId': a.key, 'answer': a.value}],
      });
      ref.invalidate(myJobsProvider);
      if (mounted) context.pushReplacement('/jobs/${job.id}/providers');
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// The first booking needs a verified phone number. After the code, the booking goes on by itself.
  Future<Job> _request(Map<String, dynamic> body) async {
    final text = jsonEncode(body);
    if (text != _sent) {
      _sent = text;
      _key = [for (var i = 0; i < 16; i++) Random.secure().nextInt(256).toRadixString(16).padLeft(2, '0')].join();
    }
    final jobs = ref.read(jobRemoteDsProvider);
    try {
      return await jobs.request(body, _key);
    } on ApiError catch (e) {
      if (e.code != 'PHONE_NOT_VERIFIED') rethrow;
      final server = ref.read(authRemoteDsProvider);
      try {
        await server.sendPhoneCode();
      } catch (e) {
        throw ApiError.from(e);
      }
      final verified = mounted &&
          await askForCode(context,
              why: 'We sent a code to your phone. We ask only once, so that nobody can book with a number that is not theirs.',
              onCode: server.verifyPhone,
              onSendAgain: server.sendPhoneCode);
      if (!verified) throw const ApiError('Enter the SMS code to finish your booking.');
      return jobs.request(body, _key);
    }
  }

  @override
  Widget build(BuildContext context) {
    final services = ref.watch(categoryControllerProvider);
    return AppScaffold(
      appBar: const GradientAppBar(title: 'Book a service'),
      body: services.when(
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (e, _) => TryAgain(error: e, onRetry: () => ref.invalidate(categoryControllerProvider)),
        data: (all) {
          final service = all.where((s) => s.id == widget.categoryId).firstOrNull;
          return service == null ? const Center(child: Text('We do not offer this service right now.')) : _formFor(service);
        },
      ),
    );
  }

  Widget _formFor(ServiceCategory service) {
    const gap = SizedBox(height: 20);
    return Form(
      key: _form,
      child: SingleChildScrollView(
        padding: const EdgeInsets.all(20),
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
          Text(service.name, style: const TextStyle(fontSize: 22, fontWeight: FontWeight.bold)),
          gap,
          if (service.pricingType == 'FIXED') ...[
            const Text('How big is it?'),
            const SizedBox(height: 8),
            Wrap(spacing: 8, runSpacing: 8, children: [
              for (final size in service.sizes)
                ChoiceChip(
                    label: Text(size.name),
                    selected: _size == size.id,
                    onSelected: (_) => setState(() => _size = size.id)),
            ]),
            gap,
          ],
          if (service.pricingType == 'HOURLY') ...[
            DropdownButtonFormField<int>(
              value: _hours,
              decoration: const InputDecoration(labelText: 'How many hours?'),
              items: [for (var h = 2; h <= 8; h++) DropdownMenuItem(value: h, child: Text('$h hours'))],
              onChanged: (hours) => _hours = hours!,
            ),
            const Text('A bedsitter takes about 2 hours, and each bedroom about 1 more.'),
            gap,
          ],
          for (final question in service.questions) ...[_question(question), gap],
          OutlinedButton(
              onPressed: _pickTime, child: Text(_startsAt == null ? 'Choose a day and time' : '${kenyaTime(_startsAt!)}. Change')),
          gap,
          ..._place(),
          gap,
          TextFormField(
              controller: _estate,
              maxLength: 120,
              decoration: const InputDecoration(labelText: 'Estate', hintText: 'For example Olekasasi'),
              validator: (text) => text!.trim().isEmpty ? 'Write your estate.' : null),
          TextFormField(
              controller: _landmark,
              maxLength: 200,
              decoration: const InputDecoration(labelText: 'Landmark', hintText: 'For example blue gate near the Total station'),
              validator: (text) => text!.trim().isEmpty ? 'Write a landmark, so the provider finds you.' : null),
          const Text('The provider sees your estate and landmark only after you have paid.'),
          gap,
          TextFormField(
              controller: _details,
              maxLines: 3,
              maxLength: 1000,
              decoration: const InputDecoration(labelText: 'Anything else? (optional)', helperText: 'Please leave out phone numbers.')),
          gap,
          GradientButton(text: 'See who can come', isLoading: _busy, onPressed: () => _send(service)),
        ]),
      ),
    );
  }

  List<Widget> _place() => switch (_hasPlace) {
        null => [
            const Text('Finding where you are...'),
            Align(alignment: Alignment.centerLeft, child: TextButton(onPressed: _useArea, child: const Text('Choose an area instead'))),
          ],
        true => [
            const Text('We use the place where you are now.'),
            Align(alignment: Alignment.centerLeft, child: TextButton(onPressed: _useArea, child: const Text('The job is somewhere else'))),
          ],
        false => [
            DropdownButtonFormField<int>(
              value: _area,
              decoration: const InputDecoration(labelText: 'Area'),
              items: [for (final area in _areas) DropdownMenuItem(value: area.id, child: Text(area.name))],
              onChanged: (area) => setState(() => _area = area),
            ),
          ],
      };

  Widget _question(ServiceQuestion question) {
    String? check(String? answer) => answer == null || answer.trim().isEmpty ? 'Please answer this.' : null;
    return question.choices.isEmpty
        ? TextFormField(
            maxLength: 300,
            decoration: InputDecoration(labelText: question.text),
            onChanged: (answer) => _answers[question.id] = answer,
            validator: check)
        : DropdownButtonFormField<String>(
            decoration: InputDecoration(labelText: question.text),
            items: [for (final choice in question.choices) DropdownMenuItem(value: choice, child: Text(choice))],
            onChanged: (answer) => _answers[question.id] = answer!,
            validator: check);
  }
}
