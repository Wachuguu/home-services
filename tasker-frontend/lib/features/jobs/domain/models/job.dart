/// A job as this person may see it. The server leaves out what they may not see yet,
/// so an empty [estate] means "after payment", not "unknown".
class Job {
  final String id;
  final String status;
  final String service;
  final String pricingType;
  final String? size;
  final int? hours;
  final DateTime startsAt;
  final String description;
  final String area;
  final String? estate;
  final String? landmark;
  final int? distanceKm;
  final String? clientName;
  final String? providerName;

  /// The whole price, or the call-out fee on a quote job. Empty until a provider is chosen.
  final int? priceKes;

  /// What the provider receives after our commission. Only the provider sees it.
  final int? youGetKes;

  /// The provider who is deciding now, and until when.
  final String? askedName;
  final DateTime? answerBy;
  final DateTime? payBy;

  final List<({String question, String answer})> answers;
  final List<JobQuestion> questions;
  final List<JobQuestion> canAsk;

  /// What this person can do now. The server decides, so the app never guesses from the status.
  final Set<String> steps;
  final String serviceId;
  final List<String> photos;

  final Visit? visit;

  /// The answer of the server, to keep for a moment without signal.
  final Map<String, dynamic> raw;

  /// Set when there was no connection, and this is what we knew at that time. Then nothing can be done.
  final DateTime? savedAt;

  Job.fromJson(Map<String, dynamic> json, {this.savedAt})
      : id = json['id'],
        status = json['status'],
        service = json['service'] ?? '',
        pricingType = json['pricingType'] ?? 'FIXED',
        size = json['size'],
        hours = json['hours'],
        startsAt = DateTime.parse(json['startsAt']),
        description = json['description'] ?? '',
        area = json['area'] ?? '',
        estate = json['estate'],
        landmark = json['landmark'],
        distanceKm = json['distanceKm'],
        clientName = json['client']?['name'],
        providerName = json['provider']?['name'],
        priceKes = json['priceKes'],
        youGetKes = json['youGetKes'],
        askedName = json['invitation']?['providerName'],
        answerBy = _time(json['invitation']?['answerBy']),
        payBy = _time(json['payBy']),
        answers = [for (final a in json['answers'] ?? []) (question: a['question'] as String, answer: a['answer'] as String)],
        questions = [for (final q in json['questions'] ?? []) JobQuestion.fromJson(q)],
        canAsk = [for (final q in json['canAsk'] ?? []) JobQuestion.fromJson(q)],
        serviceId = '${json['serviceId'] ?? ''}',
        photos = List<String>.from(json['photos'] ?? []),
        raw = json,
        visit = json['visit'] == null ? null : Visit.fromJson(json['visit']),
        steps = savedAt != null ? const {} : {...List<String>.from(json['steps'] ?? [])};

  /// For example "House cleaning, 1 bedroom" or "Cleaning help, 4 hours".
  String get title => [service, if (size != null) size, if (hours != null) '$hours hours'].join(', ');

  /// Paid and not ended long ago: both sides may call each other. The server decides, this only avoids useless questions.
  bool get mayHaveContact =>
      const {'BOOKED', 'ON_THE_WAY', 'INSPECTING', 'IN_PROGRESS', 'RETURN_DUE', 'AWAITING_CONFIRMATION', 'DISPUTED'}.contains(status);

  /// The provider is expected, so the client has a start code.
  bool get hasCode => clientName != null && (status == 'BOOKED' || status == 'ON_THE_WAY');

  /// First name only, for sentences.
  String get providerFirstName => (providerName ?? askedName)?.split(' ').first ?? 'The provider';

  static DateTime? _time(Object? text) => text == null ? null : DateTime.parse(text as String);
}

/// The planned or latest visit of a paid job.
class Visit {
  final DateTime setOffFrom;
  final DateTime? setOffAt;
  final DateTime? arrivedAt;

  /// Too many wrong codes. Our team must make a new one.
  final bool codeLocked;

  /// The phone gave no location at the door, so a photo of the work area helps the provider later.
  final bool needsPhoto;

  /// The provider is or was at the door and nobody opened.
  final Absence? absence;

  Visit.fromJson(Map<String, dynamic> json)
      : setOffFrom = DateTime.parse(json['setOffFrom']),
        setOffAt = Job._time(json['setOffAt']),
        arrivedAt = Job._time(json['arrivedAt']),
        codeLocked = json['codeLocked'] ?? false,
        needsPhoto = json['needsPhoto'] ?? false,
        absence = json['absence'] == null ? null : Absence.fromJson(json['absence']);
}

/// "No one is here": the provider calls and waits, reports it, the client can answer, and our team decides.
class Absence {
  final DateTime openedAt;
  final bool callTapped;

  /// The wait is over.
  final DateTime submitFrom;
  final DateTime? submittedAt;

  /// Until when the client can answer. Empty before the report was sent.
  final DateTime? answerBy;
  final bool answered;

  /// Our team decides within a day after the time to answer.
  DateTime? get decidedBy => answerBy?.add(const Duration(days: 1));

  Absence.fromJson(Map<String, dynamic> json)
      : openedAt = DateTime.parse(json['openedAt']),
        callTapped = json['callTapped'] ?? false,
        submitFrom = DateTime.parse(json['submitFrom']),
        submittedAt = Job._time(json['submittedAt']),
        answerBy = Job._time(json['answerBy']),
        answered = json['answered'] ?? false;
}

/// What the client buys before the visit. There are no prices in it.
class ShoppingList {
  final String warning;
  final List<ShoppingLine> lines;

  ShoppingList.fromJson(Map<String, dynamic> json)
      : warning = json['warning'],
        lines = [for (final line in json['items']) (id: line['id'] as String, name: line['name'] as String, quantity: line['quantity'] as String, bought: line['bought'] as bool)];
}

/// [id] is empty for a line that was not sent yet.
typedef ShoppingLine = ({String id, String name, String quantity, bool bought});

/// What cancelling costs right now.
class CancelCost {
  final int refundKes, feeKes;

  /// Our team looks at the fee first. The refund goes back at once.
  final bool adminDecides;

  CancelCost.fromJson(Map<String, dynamic> json)
      : refundKes = json['refundKes'],
        feeKes = json['feeKes'],
        adminDecides = json['adminDecides'];
}

/// A ready-made question. [answer] is empty while the client has not answered.
class JobQuestion {
  final String id;
  final String text;
  final List<String> choices;
  final String? answer;

  JobQuestion.fromJson(Map<String, dynamic> json)
      : id = '${json['id']}',
        text = json['question'] ?? json['text'] ?? '',
        choices = List<String>.from(json['choices'] ?? []),
        answer = json['answer'];
}

/// How to reach the other side of a paid job, and where it is.
class Contact {
  final String name;
  final String phone;
  final String estate;
  final String landmark;
  final double? latitude;
  final double? longitude;

  Contact.fromJson(Map<String, dynamic> json)
      : name = json['name'],
        phone = json['phoneNumber'],
        estate = json['estate'],
        landmark = json['landmark'],
        latitude = (json['latitude'] as num?)?.toDouble(),
        longitude = (json['longitude'] as num?)?.toDouble();
}
