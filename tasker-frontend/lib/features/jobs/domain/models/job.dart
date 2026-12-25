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

  /// From the start code on.
  final Work? work;

  /// A reported problem, or a payout that our team checks with both sides.
  final Problem? problem;

  /// "I felt unsafe" is possible, also long after the job. Always false for the provider.
  final bool canSayUnsafe;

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
        problem = json['problem'] == null ? null : Problem.fromJson(json['problem']),
        canSayUnsafe = savedAt == null && json['canSayUnsafe'] == true,
        work = json['work'] == null ? null : Work.fromJson(json['work']),
        visit = json['visit'] == null ? null : Visit.fromJson(json['visit']),
        steps = savedAt != null ? const {} : {...List<String>.from(json['steps'] ?? [])};

  /// For example "House cleaning, 1 bedroom" or "Cleaning help, 4 hours".
  String get title => [service, if (size != null) size, if (hours != null) '$hours hours'].join(', ');

  /// Paid and not ended long ago: both sides may call each other. The server decides, this only avoids useless questions.
  bool get mayHaveContact =>
      const {'BOOKED', 'ON_THE_WAY', 'INSPECTING', 'IN_PROGRESS', 'RETURN_DUE', 'AWAITING_CONFIRMATION', 'DISPUTED'}.contains(status);

  /// The provider is expected, so the client has a start code.
  bool get hasCode => clientName != null && const {'BOOKED', 'ON_THE_WAY', 'RETURN_DUE'}.contains(status);

  /// The provider is on the way or at the door. A return visit keeps its own status.
  bool get isOnTheWay => status == 'ON_THE_WAY' || status == 'RETURN_DUE' && visit?.setOffAt != null;

  /// What the client has paid or pays in all. After a visit without work only the call-out fee is left.
  int? get wholeKes => work?.visitOnly == true ? priceKes : work?.labourKes ?? priceKes;

  /// The work has ended, and the page only asks or says one thing.
  bool get isAfterWork =>
      status == 'AWAITING_CONFIRMATION' ||
      status == 'DISPUTED' ||
      status == 'COMPLETED' && (clientName == null || problem != null) ||
      status == 'CANCELLED' && problem != null;

  /// First name only, for sentences.
  String get providerFirstName => (providerName ?? askedName)?.split(' ').first ?? 'The provider';

  static DateTime? _time(Object? text) => text == null ? null : DateTime.parse(text as String);
}

/// What both sides see from the start code to the end.
class Work {
  final DateTime startedAt;

  /// Hourly jobs: the end of the time that was paid.
  final DateTime? paidUntil;

  /// Quote jobs: the whole paid labour price. The call-out fee is part of it.
  final int? labourKes;
  final Change? change;
  final ReturnVisit? returnVisit;
  final Finish? finish;

  /// Only the call-out fee is left.
  final bool visitOnly;

  /// For the provider only, while working.
  final Limits? limits;

  /// While the finished work waits for the client's answer.
  final Payday? payday;

  Work.fromJson(Map<String, dynamic> json)
      : startedAt = DateTime.parse(json['startedAt']),
        paidUntil = Job._time(json['paidUntil']),
        labourKes = json['labourKes'],
        change = json['change'] == null ? null : Change.fromJson(json['change']),
        returnVisit = json['returnVisit'] == null ? null : ReturnVisit.fromJson(json['returnVisit']),
        finish = json['finish'] == null ? null : Finish.fromJson(json['finish']),
        visitOnly = json['visitOnly'] ?? false,
        payday = json['payday'] == null ? null : Payday.fromJson(json['payday']),
        limits = json['limits'] == null ? null : Limits.fromJson(json['limits']);
}

/// When the money is paid, or when our team answers.
class Payday {
  final DateTime confirmBy;
  final bool underReview, newProvider;
  final DateTime? decideBy;

  /// For the client: our team looks first, so the app does not promise an automatic payment.
  final bool willBeChecked;

  Payday.fromJson(Map<String, dynamic> json)
      : confirmBy = DateTime.parse(json['confirmBy']),
        underReview = json['underReview'] ?? false,
        newProvider = json['newProvider'] ?? false,
        decideBy = Job._time(json['decideBy']),
        willBeChecked = json['willBeChecked'] ?? false;
}

/// Words or a photo about a problem.
typedef Told = ({String? text, String? photoId});

/// Something is wrong, or our team asks both sides.
class Problem {
  /// NOT_FINISHED, BROKEN, CASH, UNSAFE or OTHER. Empty when only the payment is checked. The provider never gets UNSAFE.
  final String? kind, reason;

  /// Until when something can be added.
  final DateTime? evidenceUntil, decideBy;
  final List<Told> mine, theirs;
  final ({int refundKes, String reason})? decision;

  Problem.fromJson(Map<String, dynamic> json)
      : kind = json['kind'],
        reason = json['reason'],
        evidenceUntil = Job._time(json['evidenceUntil']),
        decideBy = Job._time(json['decideBy']),
        mine = _told(json['mine']),
        theirs = _told(json['theirs']),
        decision = json['decision'] == null ? null : (refundKes: json['decision']['refundKes'], reason: json['decision']['reason'] ?? '');

  bool get isUnsafe => kind == 'UNSAFE';
  bool get canAdd => decision == null && evidenceUntil != null && DateTime.now().isBefore(evidenceUntil!);

  static List<Told> _told(Object? list) => [for (final it in list as List? ?? []) (text: it['text'], photoId: it['photoId'])];
}

/// Something that waits for an answer or a payment: the labour price, another size, more hours or more labour.
class Change {
  final String id;

  /// LABOUR, SIZE, HOURS or EXTRA_LABOUR.
  final String kind;
  final bool sentByMe;
  final String? size;
  final int? hours, labourKes;

  /// Less than zero goes back to the client.
  final int dueKes;
  final int priceAfterKes;
  final int? youGetAfterKes;
  final String? reason, photoId;

  /// The other side agreed, and the client still has to pay.
  final bool approved;
  final DateTime answerBy;

  Change.fromJson(Map<String, dynamic> json)
      : id = json['id'],
        kind = json['kind'],
        sentByMe = json['sentByMe'],
        size = json['size'],
        hours = json['hours'],
        labourKes = json['labourKes'],
        dueKes = json['dueKes'],
        priceAfterKes = json['priceAfterKes'],
        youGetAfterKes = json['youGetAfterKes'],
        reason = json['reason'],
        photoId = json['photoId'],
        approved = json['status'] == 'APPROVED',
        answerBy = DateTime.parse(json['answerBy']);

  /// For example "1 more hour" or "2 bedrooms".
  String get what => switch (kind) {
        'LABOUR' => 'Labour',
        'SIZE' => size ?? 'Another size',
        'HOURS' => hours == 1 ? '1 more hour' : '$hours more hours',
        _ => 'Extra labour',
      };
}

/// Coming back once with the parts that the client bought.
class ReturnVisit {
  final DateTime latest;
  final bool agreed, moved, proposedByMe;

  /// A time that waits for an answer.
  final DateTime? proposedFor;

  ReturnVisit.fromJson(Map<String, dynamic> json)
      : latest = DateTime.parse(json['latest']),
        agreed = json['agreed'],
        moved = json['moved'],
        proposedByMe = json['proposedByMe'],
        proposedFor = Job._time(json['proposedFor']);
}

class Finish {
  final DateTime finishedAt;

  /// Hourly jobs: paid time that was not used.
  final int minutesLeft;
  final DateTime? moreWorkUntil;
  final String? photoId;

  Finish.fromJson(Map<String, dynamic> json)
      : finishedAt = DateTime.parse(json['finishedAt']),
        minutesLeft = json['minutesLeft'],
        moreWorkUntil = Job._time(json['moreWorkUntil']),
        photoId = json['photoId'];
}

/// What the provider can fill in. The server checks it again.
class Limits {
  final int commissionPercent, answerMinutes;
  final DateTime? sizeUntil, returnUntil;
  final int? mostLabourKes, mostHours;

  Limits.fromJson(Map<String, dynamic> json)
      : commissionPercent = json['commissionPercent'],
        answerMinutes = json['answerMinutes'],
        sizeUntil = Job._time(json['sizeUntil']),
        returnUntil = Job._time(json['returnUntil']),
        mostLabourKes = json['mostLabourKes'],
        mostHours = json['mostHours'];

  int youGet(int kes) => kes - kes * commissionPercent ~/ 100;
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
