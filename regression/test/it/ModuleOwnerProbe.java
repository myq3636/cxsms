package it;

import com.king.gmms.ha.ModuleOwner;

/** A second process for ModuleOwnerIT: claims the module named by args[0], prints the claim, exits 0 (or is halted with 1) */
public class ModuleOwnerProbe extends ItSupport {
	public static void main(String[] a) throws Exception {
		boot();
		ModuleOwner.claim(a[0]);
		System.out.println("CLAIMED " + jedis.get("system:module:owner:" + a[0]));
		System.out.flush();
		Runtime.getRuntime().halt(0);
	}
}
