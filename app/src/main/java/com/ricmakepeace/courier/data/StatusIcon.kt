package com.ricmakepeace.courier.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeliveryDining
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * The status's symbol, shared by the list (ui/) and the notification icons (work/StatusIcons),
 * so neither depends on the other. A vector description only; nothing here draws.
 */
val DeliveryStatus.icon: ImageVector
    get() = when (this) {
        DeliveryStatus.DELIVERED -> Icons.Rounded.Check
        DeliveryStatus.IN_TRANSIT -> Icons.Rounded.LocalShipping
        DeliveryStatus.OUT_FOR_DELIVERY -> Icons.Rounded.DeliveryDining
        DeliveryStatus.READY_FOR_PICKUP -> Icons.Rounded.Storefront
        DeliveryStatus.INFO_RECEIVED -> Icons.Rounded.Inventory2
        DeliveryStatus.FAILED_ATTEMPT -> Icons.Rounded.ErrorOutline
        DeliveryStatus.EXCEPTION -> Icons.Rounded.Warning
        DeliveryStatus.FROZEN -> Icons.Rounded.AcUnit
        DeliveryStatus.NOT_FOUND -> Icons.Rounded.HourglassEmpty
    }
