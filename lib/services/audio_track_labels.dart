import 'package:video_player/video_player.dart';

String audioTrackTitle(VideoAudioTrack track, int index) {
  final label = track.label?.trim();
  if (label != null && label.isNotEmpty) return label;

  final language = track.language?.trim();
  if (language != null &&
      language.isNotEmpty &&
      language.toLowerCase() != 'und') {
    return language;
  }
  return 'Audio track ${index + 1}';
}

String audioTrackDescription(VideoAudioTrack track) {
  final details = <String>[];
  final language = track.language?.trim();
  if (language != null &&
      language.isNotEmpty &&
      language.toLowerCase() != 'und') {
    details.add(language);
  }
  final codec = track.codec?.trim();
  if (codec != null && codec.isNotEmpty) details.add(codec.toUpperCase());
  final channelCount = track.channelCount;
  if (channelCount != null && channelCount > 0) {
    details.add('$channelCount channels');
  }
  return details.join(' · ');
}
