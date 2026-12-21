/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera

class SecureCameraActivity : CameraActivity() {
    override fun isSecureLaunch(): Boolean = true
}
