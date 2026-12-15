package libri.app.ink

import android.graphics.Shader

/**
 * What a paper gives an ink. [height]: a gray tile repeating at the paper's size, 0 a valley and 1 a peak (null: flat).
 * [tooth], [thirst], [give] (0..1): how much of the height the ink feels, how far a wet edge creeps, how far the sheet
 * takes an impression. [key] identifies the sheet, since every bake makes a new one. [grain]: the width of the height's
 * ridges on the page in device px (0 for none); a thinner stroke is not cut by the paper.
 */
class Sheet(val height: Shader?, val tooth: Float, val thirst: Float, val give: Float, val key: String, val grain: Float = 0f)
