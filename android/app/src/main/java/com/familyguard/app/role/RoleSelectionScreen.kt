/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Unified First-Launch Role Selection & Rev 1.3 IP/Copyright Screen.
 */
package com.familyguard.app.role

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.familyguard.core.offline.IpLegalNotice
import com.familyguard.core.theme.FamilyGuardColors
import com.familyguard.core.theme.FamilyGuardTheme

@Composable
fun RoleSelectionScreen(
    onSelectParent: () -> Unit,
    onSelectChild: () -> Unit
) {
    var showAboutDialog by remember { mutableStateOf(false) }

    FamilyGuardTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = FamilyGuardColors.NeutralBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Spacer(modifier = Modifier.height(12.dp))

                // Brand Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = IpLegalNotice.PRODUCT_NAME,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = FamilyGuardColors.PrimaryNavy
                        )
                        Text(
                            text = "Unified Parental Control · v${IpLegalNotice.APP_VERSION}",
                            fontSize = 13.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                    }
                    IconButton(onClick = { showAboutDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "About & Copyright",
                            tint = FamilyGuardColors.PrimaryNavy
                        )
                    }
                }

                Text(
                    text = "Choose how this device will be used. Parent Mode and Child Mode are strictly isolated inside separate encrypted stores.",
                    fontSize = 14.sp,
                    color = FamilyGuardColors.BodyText,
                    lineHeight = 20.sp
                )

                // Parent Mode Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.5.dp, FamilyGuardColors.PrimaryNavy, RoundedCornerShape(16.dp))
                        .clickable { onSelectParent() },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(FamilyGuardColors.PrimaryNavy),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Person, contentDescription = null, tint = Color.White)
                            }
                            Column {
                                Text(
                                    text = "Parent / Guardian Mode",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = FamilyGuardColors.PrimaryNavy
                                )
                                Text(
                                    text = "Manage rules, sign in directly & issue 256-bit pairing QRs",
                                    fontSize = 12.sp,
                                    color = FamilyGuardColors.SecondaryText
                                )
                            }
                        }
                        Text(
                            text = "• Sign in directly inside the app (no Web Console required)\n• Generate 15-minute 256-bit single-use Child pairing QR codes\n• Sign policies with hardware-backed ECDSA P-256 keys\n• Automatic two-way reconnection & resync after offline periods",
                            fontSize = 13.sp,
                            color = FamilyGuardColors.BodyText,
                            lineHeight = 19.sp
                        )
                        Button(
                            onClick = onSelectParent,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FamilyGuardColors.AccentBlue,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Continue as Parent / Guardian", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Child Mode Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.5.dp, FamilyGuardColors.StatusEnforcedText, RoundedCornerShape(16.dp))
                        .clickable { onSelectChild() },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(FamilyGuardColors.StatusEnforcedText),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White)
                            }
                            Column {
                                Text(
                                    text = "Child Device Mode",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = FamilyGuardColors.PrimaryNavy
                                )
                                Text(
                                    text = "Scan Parent QR to activate screen time & web protection",
                                    fontSize = 12.sp,
                                    color = FamilyGuardColors.SecondaryText
                                )
                            }
                        }
                        Text(
                            text = "• Isolated device identity (zero Guardian tokens stored)\n• Verifies Guardian ECDSA P-256 policy signatures\n• Local-only DNS web shield, bedtime & app limits\n• Switching out of Child Mode requires verified Guardian PIN",
                            fontSize = 13.sp,
                            color = FamilyGuardColors.BodyText,
                            lineHeight = 19.sp
                        )
                        Button(
                            onClick = onSelectChild,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FamilyGuardColors.AccentBlue,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Continue as Child Device", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Rev 1.3 IP & Copyright Footer
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAboutDialog = true }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = IpLegalNotice.COPYRIGHT_LINE,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        text = "Zero-Cost Starter Tier · Tap for IP, Trademark & Open-Source Notices",
                        fontSize = 11.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                }
            }
        }
    }

    if (showAboutDialog) {
        AboutLegalDialog(onDismiss = { showAboutDialog = false })
    }
}

@Composable
fun AboutLegalDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "About ${IpLegalNotice.PRODUCT_NAME} v${IpLegalNotice.APP_VERSION}",
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = IpLegalNotice.COPYRIGHT_LINE,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = FamilyGuardColors.PrimaryNavy
                )
                Text(
                    text = IpLegalNotice.TRADEMARK_NOTICE,
                    fontSize = 12.sp,
                    color = FamilyGuardColors.BodyText
                )
                HorizontalDivider()
                Text(
                    text = IpLegalNotice.ZERO_COST_DISCLOSURE,
                    fontSize = 12.sp,
                    color = FamilyGuardColors.BodyText
                )
                HorizontalDivider()
                Text(
                    text = IpLegalNotice.THIRD_PARTY_ATTRIBUTIONS,
                    fontSize = 11.sp,
                    color = FamilyGuardColors.SecondaryText
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
