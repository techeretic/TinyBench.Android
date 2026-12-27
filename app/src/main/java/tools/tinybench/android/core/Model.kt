package tools.tinybench.android.core

import androidx.annotation.StringRes
import tools.tinybench.android.R

/**
 * A model that isn't in the app. Someone downloads it in the browser, as the app has no internet, and chooses the file.
 * The files are TinyBench's own copies, the same as on the website (ai-catalog.js there), each at one version for good.
 */
enum class Model(
    @param:StringRes val title: Int,
    val fileName: String,
    val bytes: Long,
    val sha256: String,
    private val copy: String,
    /** Its name where its makers published it. */
    val source: String,
    val license: String,
) {
    FACES(
        R.string.model_faces, "face_detection_yunet_2023mar.onnx", 232_589, "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4",
        "pshetye/opencv-face_detection_yunet/resolve/c8a8ac8fd23287bbfa6f35a1464d02344ebf23a7", "opencv/face_detection_yunet", "MIT",
    ),
    PLATES(
        R.string.model_plates, "license_plate_detection_lpd_yunet_2023mar.onnx", 4_146_213, "6d4978a7b6d25514d5e24811b82bfb511d166bdd8ca3b03aa63c1623d4d039c7",
        "pshetye/opencv-license_plate_detection_yunet/resolve/b6dc7b917de0d2a58b1a6ecf5a2eeca20f86842e", "opencv/license_plate_detection_yunet", "Apache 2.0",
    ),
    UPSCALE_PHOTO(
        R.string.model_upscale_photo, "realesr-general-x4v3.onnx", 4_866_417, "1940a93ee08283a0a7286183186357b1688fe9fa8ede74604b424586aaddf112",
        "pshetye/CoderViking-realesr-general-x4v3-onnx/resolve/25ad41990ff708538e69dead6aa1e94c89e87f3f", "CoderViking/realesr-general-x4v3-onnx", "BSD 3-Clause",
    ),
    UPSCALE_ART(
        R.string.model_upscale_art, "animevideov3_nchw_256x256_fp32.onnx", 2_494_775, "139f166bd2b955c7d4cd31ca2616eb97dacc4365c1c315d880735ce72a0663d9",
        "pshetye/Tomoali-realesr-animevideov3-onnx/resolve/b2522af7ec00e6751758e1f2d3d860a15bb18b05", "Tomoali/realesr-animevideov3-onnx", "BSD 3-Clause",
    ),
    ;

    val address get() = "https://$HOST/$copy/$fileName?download=true"

    companion object { const val HOST = "huggingface.co" }
}
