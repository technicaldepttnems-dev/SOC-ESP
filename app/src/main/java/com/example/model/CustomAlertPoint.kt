package com.example.model

enum class CustomAlertCategory(val label: String) {
  SPEED_LIMIT("Tốc độ tối đa"),
  CAMERA("Camera phạt nguội"),
  TRAFFIC_LIGHT("Camera đèn đỏ"),
  ROAD_SIGN("Biển báo"),
}

data class CustomAlertPoint(
  val id: String,
  val label: String,
  val latitude: Double,
  val longitude: Double,
  val category: CustomAlertCategory,
  val speedLimit: Int = 50,
  val roadSign: RoadSignType = RoadSignType.RESIDENTIAL_IN,
  val radiusMeters: Int = 300,
) {
  fun summaryText(): String = when (category) {
    CustomAlertCategory.SPEED_LIMIT -> "Tốc độ tối đa $speedLimit km/h"
    CustomAlertCategory.CAMERA -> "Camera phạt nguội"
    CustomAlertCategory.TRAFFIC_LIGHT -> "Camera đèn đỏ"
    CustomAlertCategory.ROAD_SIGN -> roadSign.labelVi
  }
}
