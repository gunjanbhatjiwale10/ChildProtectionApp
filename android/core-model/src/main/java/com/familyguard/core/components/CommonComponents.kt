package com.familyguard.core.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.familyguard.core.theme.FamilyGuardColors

/**
 * Enforcement Status Enum per Section 3.1 & 3.2
 */
enum class EnforcementStatus(val label: String, val bg: Color, val text: Color) {
    CONFIGURED("Configured", FamilyGuardColors.StatusConfiguredBg, FamilyGuardColors.StatusConfiguredText),
    PENDING("Pending Sync", FamilyGuardColors.StatusPendingBg, FamilyGuardColors.StatusPendingText),
    ACKNOWLEDGED("Acknowledged", FamilyGuardColors.StatusAckBg, FamilyGuardColors.StatusAckText),
    ENFORCED("Enforced", FamilyGuardColors.StatusEnforcedBg, FamilyGuardColors.StatusEnforcedText),
    DEGRADED("Degraded", FamilyGuardColors.StatusDegradedBg, FamilyGuardColors.StatusDegradedText),
    UNSUPPORTED("Unsupported", FamilyGuardColors.StatusUnsupportedBg, FamilyGuardColors.StatusUnsupportedText),
    UNKNOWN("Unknown", FamilyGuardColors.StatusConfiguredBg, FamilyGuardColors.StatusConfiguredText)
}

/**
 * Reusable Status Chip Component (UI Specification Section 2.3)
 */
@Composable
fun StatusChip(
    status: EnforcementStatus,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(status.bg)
            .border(1.dp, status.text.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = status.label,
            color = status.text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Reusable Usage Progress Bar with Mandatory Numeric Value (Never color alone per Section 2.3)
 */
@Composable
fun UsageProgressBar(
    usedMinutes: Int,
    limitMinutes: Int,
    modifier: Modifier = Modifier
) {
    val progress = if (limitMinutes > 0) (usedMinutes.toFloat() / limitMinutes.toFloat()).coerceIn(0f, 1f) else 0f
    val isOverLimit = usedMinutes >= limitMinutes && limitMinutes > 0

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val usedHours = usedMinutes / 60
            val usedMins = usedMinutes % 60
            val limitHours = limitMinutes / 60
            val limitMins = limitMinutes % 60

            Text(
                text = "${usedHours}h ${usedMins}m used",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Limit: ${limitHours}h ${limitMins}m",
                style = MaterialTheme.typography.bodyMedium,
                color = FamilyGuardColors.SecondaryText
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = if (isOverLimit) FamilyGuardColors.WarningText else FamilyGuardColors.AccentBlue,
            trackColor = FamilyGuardColors.NeutralBackground
        )
    }
}

/**
 * Metric Card Component
 */
@Composable
fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    freshnessTimestamp: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.CardBackground),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title.uppercase(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = FamilyGuardColors.SecondaryText,
                letterSpacing = 0.5.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = FamilyGuardColors.PrimaryNavy
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = FamilyGuardColors.BodyText
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Updated: $freshnessTimestamp",
                fontSize = 10.sp,
                color = FamilyGuardColors.MutedText
            )
        }
    }
}

/**
 * Empty State Component with Primary Call To Action
 */
@Composable
fun EmptyStateView(
    title: String,
    description: String,
    actionButtonText: String,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = FamilyGuardColors.PrimaryNavy
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = FamilyGuardColors.SecondaryText,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onActionClick,
            modifier = Modifier.height(48.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
        ) {
            Text(text = actionButtonText, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * Error Panel with Plain Language Problem, Retry CTA, and Secondary Support Path
 */
@Composable
fun ErrorPanelView(
    errorMessage: String,
    onRetryClick: () -> Unit,
    onSupportClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.ErrorSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, FamilyGuardColors.ErrorBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Connection / Sync Issue",
                fontWeight = FontWeight.Bold,
                color = FamilyGuardColors.ErrorText,
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = errorMessage,
                color = FamilyGuardColors.ErrorText,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRetryClick,
                    modifier = Modifier.height(40.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.ErrorText)
                ) {
                    Text("Retry", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onSupportClick,
                    modifier = Modifier.height(40.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Contact Support", fontSize = 12.sp, color = FamilyGuardColors.ErrorText)
                }
            }
        }
    }
}
