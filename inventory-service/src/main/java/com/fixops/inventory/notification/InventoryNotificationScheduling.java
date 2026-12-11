package com.fixops.inventory.notification;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
@Configuration(proxyBeanMethods=false)
@EnableScheduling
@ConditionalOnProperty(name="FIXOPS_V4_INVENTORY_PUBLISH_ENABLED",havingValue="true")
class InventoryNotificationScheduling {}
