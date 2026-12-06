package cn.workpanel.module.customer.api;

import cn.workpanel.core.Actor;

/** Published synchronously while the customer row is locked. */
public record CustomerRoutingChanged(Actor actor, String customerId) {}
