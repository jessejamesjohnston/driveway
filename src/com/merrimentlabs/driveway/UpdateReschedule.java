// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * After Driveway is updated, puts the weekly update check's job in line with the switch
 * (UpdateJob.sync), as the other Merriment Labs apps do: a job left by an older version (0.3.1's
 * was not kept across a restart and could run any time in its week) is replaced at the update
 * itself, not only when Driveway is next opened. Asks GitHub nothing. Not exported: Android sends
 * MY_PACKAGE_REPLACED to the updated app only.
 */
public final class UpdateReschedule extends BroadcastReceiver {
  @Override
  public void onReceive(Context c, Intent intent) {
    if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
    UpdateJob.sync(c);
  }
}
