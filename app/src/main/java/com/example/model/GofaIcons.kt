package com.example.model

/** Thứ tự phải trùng với GOFA_PIX trong firmware/gofa_icons.h */
object GofaIcons {
  val NAMES: List<String> =
    listOf(30, 40, 50, 60, 70, 80, 90, 100, 120).map { "speed_$it" } + listOf(
      "no_overtaking", "end_no_overtaking", "urban_start", "urban_end",
      "no_parking", "no_stopping", "no_parking_odd", "no_parking_even",
      "no_left", "no_right", "no_uturn_left", "no_uturn_right",
      "no_left_uturn", "no_right_uturn",
      "cam", "cam_speed", "cam_redlight", "cam_ai",
    )

  val SPEED_IDS = 0..8
  val ALERT_IDS = 9 until NAMES.size

  fun speedOf(id: Int): Int? = if (id in SPEED_IDS) NAMES[id].removePrefix("speed_").toInt() else null
  fun speedIcon(limit: Int): Int = NAMES.indexOf("speed_$limit")
  fun isCamera(id: Int): Boolean = id >= 0 && NAMES[id].startsWith("cam")

  fun signType(id: Int): RoadSignType = if (id < 0) RoadSignType.NONE else when (NAMES[id]) {
    "no_overtaking" -> RoadSignType.NO_OVERTAKE
    "end_no_overtaking" -> RoadSignType.END_NO_OVERTAKE
    "urban_start" -> RoadSignType.RESIDENTIAL_IN
    "urban_end" -> RoadSignType.RESIDENTIAL_OUT
    "no_parking", "no_stopping", "no_parking_odd", "no_parking_even" -> RoadSignType.NO_PARKING
    "no_left", "no_left_uturn" -> RoadSignType.NO_LEFT_TURN
    "no_right", "no_right_uturn" -> RoadSignType.NO_RIGHT_TURN
    "no_uturn_left", "no_uturn_right" -> RoadSignType.NO_UTURN
    "cam", "cam_speed", "cam_ai" -> RoadSignType.SPEED_CAM
    "cam_redlight" -> RoadSignType.RED_LIGHT_CAM
    else -> RoadSignType.NONE
  }
}

data class GofaSigns(
  val camIcon: Int = -1,
  val camDist: Int = 0,
  val signIcon: Int = -1,
  val signDist: Int = 0,
)
