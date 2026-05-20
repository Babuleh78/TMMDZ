package com.tmm.gazetracker

import android.graphics.PointF
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions

class GazeAnalyzer(
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val onGazeDetected: (PointF) -> Unit
) : ImageAnalysis.Analyzer {

    companion object {
        private const val SMOOTH_FACTOR = 0.2f
        private const val EYE_OPEN_THRESHOLD = 0.4f
    }

    private var prevGaze: PointF? = null

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.2f)
            .build()
    )

    @androidx.camera.core.ExperimentalGetImage
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image ?: run { imageProxy.close(); return }
        val inputImage = InputImage.fromMediaImage(
            mediaImage, imageProxy.imageInfo.rotationDegrees
        )
        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                faces.firstOrNull()?.let { face ->
                    estimateGaze(face)?.let { onGazeDetected(it) }
                }
            }
            .addOnCompleteListener { imageProxy.close() }
    }

    private fun estimateGaze(face: Face): PointF? {
        val leftOpen  = face.leftEyeOpenProbability  ?: 0f
        val rightOpen = face.rightEyeOpenProbability ?: 0f
        if (leftOpen < EYE_OPEN_THRESHOLD && rightOpen < EYE_OPEN_THRESHOLD) return null

        val faceBox = face.boundingBox
        val faceW   = faceBox.width().toFloat()
        val faceH   = faceBox.height().toFloat()
        if (faceW < 10f || faceH < 10f) return null

        val leftPts  = face.getContour(FaceContour.LEFT_EYE)?.points
        val rightPts = face.getContour(FaceContour.RIGHT_EYE)?.points

        if (leftPts.isNullOrEmpty() || rightPts.isNullOrEmpty()) return null

        // Центры каждого глаза
        val leftCx  = leftPts.map  { it.x }.average().toFloat()
        val leftCy  = leftPts.map  { it.y }.average().toFloat()
        val rightCx = rightPts.map { it.x }.average().toFloat()
        val rightCy = rightPts.map { it.y }.average().toFloat()

        // Средняя точка между глазами — это наш "ноль" для горизонтали
        val eyeMidX = (leftCx + rightCx) / 2f
        val eyeMidY = (leftCy + rightCy) / 2f

        // Расстояние между глазами — используем как единицу нормировки
        val eyeSpan = rightCx - leftCx  // всегда > 0

        // Центр лица по вертикали
        val faceCy = faceBox.exactCenterY()
        val faceMidY = (eyeMidY + faceCy) / 2f

        android.util.Log.d("GazeDebug",
            "eyeMidX=${"%.0f".format(eyeMidX)} " +
                    "eyeSpan=${"%.0f".format(eyeSpan)} " +
                    "faceW=${"%.0f".format(faceW)}"
        )

        // Горизонталь: смещение средней точки глаз от центра лица
        // нормированное на расстояние между глазами
        val faceCx = faceBox.exactCenterX()
        val dx = (eyeMidX - faceCx) / (eyeSpan * 0.5f)

        // Вертикаль: смещение средней точки глаз от вертикального центра лица
        val dy = (eyeMidY - faceMidY) / (faceH * 0.3f)

        android.util.Log.d("GazeDebug2",
            "dx=${"%.3f".format(dx)} dy=${"%.3f".format(dy)}"
        )

        // Фронтальная камера зеркалит по X → инвертируем
        val screenX = (screenWidth  / 2f - dx * screenWidth  * 2.5f)
            .coerceIn(0f, screenWidth.toFloat())
        val screenY = (screenHeight / 2f + dy * screenHeight * 2.0f)
            .coerceIn(0f, screenHeight.toFloat())

        val raw = PointF(screenX, screenY)
        val smoothed = prevGaze?.let { prev ->
            PointF(
                prev.x + SMOOTH_FACTOR * (raw.x - prev.x),
                prev.y + SMOOTH_FACTOR * (raw.y - prev.y)
            )
        } ?: raw
        prevGaze = smoothed
        return smoothed
    }

    private fun eyeGaze(
        face: Face,
        contourId: Int,
        faceCx: Float,
        faceCy: Float,
        faceW: Float,
        faceH: Float
    ): PointF? {
        val pts = face.getContour(contourId)?.points
        if (pts.isNullOrEmpty()) return null

        // Центр глазного контура
        val eyeCx = pts.map { it.x }.average().toFloat()
        val eyeCy = pts.map { it.y }.average().toFloat()

        // Смещение глаза относительно центра лица, нормированное [-1..1]
        // Это работает: при взгляде влево оба глаза смещаются влево от центра лица
        val dx = (eyeCx - faceCx) / (faceW * 0.5f)
        val dy = (eyeCy - faceCy) / (faceH * 0.5f)

        android.util.Log.d("GazeDebug",
            "contour=$contourId  dx=${"%.3f".format(dx)}  dy=${"%.3f".format(dy)}" +
                    "  eyeCx=${"%.0f".format(eyeCx)}  faceCx=${"%.0f".format(faceCx)}"
        )

        // Фронтальная камера зеркалит по X → инвертируем dx
        val screenX = (screenWidth  / 2f - dx * screenWidth  * 1.8f)
            .coerceIn(0f, screenWidth.toFloat())
        val screenY = (screenHeight / 2f + dy * screenHeight * 1.2f)
            .coerceIn(0f, screenHeight.toFloat())

        return PointF(screenX, screenY)
    }
}