/*
 * 
 * This is jemula.
 *
 *    Copyright (c) 2006-2009 Stefan Mangold, Fabian Dreier, Stefan Schmid
 *    All rights reserved. Urheberrechtlich geschuetzt.
 *    
 *    Redistribution and use in source and binary forms, with or without modification,
 *    are permitted provided that the following conditions are met:
 *    
 *      Redistributions of source code must retain the above copyright notice,
 *      this list of conditions and the following disclaimer. 
 *    
 *      Redistributions in binary form must reproduce the above copyright notice,
 *      this list of conditions and the following disclaimer in the documentation and/or
 *      other materials provided with the distribution. 
 *    
 *      Neither the name of any affiliation of Stefan Mangold nor the names of its contributors
 *      may be used to endorse or promote products derived from this software without
 *      specific prior written permission. 
 *    
 *    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY
 *    EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES
 *    OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 *    IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 *    INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING,
 *    BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA,
 *    OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 *    WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 *    ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY
 *    OF SUCH DAMAGE.
 *    
 */

package kernel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The scheduler's event queue: a stable priority queue ordered by scheduled
 * time, with same-timestamp events served FIFO.
 *
 * <p>Backed by a {@link TreeMap} keyed on time (O(log n) insert/remove-min)
 * whose values are {@link LinkedList} "buckets" of same-timestamp events in
 * arrival order. This shape matters: 802.11 scenarios routinely schedule many
 * events for the same slot boundary, and {@link JEEventScheduler} depends on
 * them being delivered in the order they were queued. Do not replace this
 * with a {@link java.util.PriorityQueue} without first adding an explicit
 * sequence-number tiebreaker to {@link JEEvent#compareTo} - plain
 * {@code PriorityQueue} is not stable and would silently reorder
 * same-timestamp events.
 */
public class JEEventList {

    private TreeMap<Long, LinkedList<JEEvent>> treeMap;

	public JEEventList() {
	    treeMap = new TreeMap<>();
	}
	
	public boolean isEmpty() {
		return treeMap.isEmpty();
	}
	
	public void add(JEEvent event) {
		if(event != null) {
            long time = event.getScheduledTime().getTime();
            // single tree traversal (computeIfAbsent) instead of the
            // previous containsKey()-then-get()/put() pair - same O(log n)
            // complexity, half the lookups, identical FIFO-per-timestamp
            // ordering since we still just append to the bucket's list.
            treeMap.computeIfAbsent(time, t -> new LinkedList<>()).add(event);
        }
	}
	
	/**
	 * Pops the earliest-scheduled event.
	 *
	 * <p>This runs once per event for the entire simulation, making it the
	 * most frequently executed operation in the kernel. It used to hand the
	 * timestamp to a helper that re-looked-up the bucket
	 * ({@code treeMap.get(time).isEmpty()}) even though {@code firstEntry()}
	 * had just returned that exact bucket - an extra O(log n) traversal per
	 * dequeue for information already in hand. Reusing the entry drops it.
	 * Ordering semantics are untouched: same TreeMap, same per-timestamp
	 * FIFO bucket, same removal rule.
	 */
    /** Inspect the earliest event without changing FIFO ordering. Null means empty. */
    public JEEvent peekFirst() {
        return treeMap.isEmpty() ? null : treeMap.firstEntry().getValue().getFirst();
    }

	public JEEvent removeFirst() {
	    JEEvent event = null;
	    if(!treeMap.isEmpty()){
            Map.Entry<Long,LinkedList<JEEvent>> first = treeMap.firstEntry();
            LinkedList<JEEvent> events = first.getValue();
            if(!events.isEmpty()) {
                event = events.removeFirst();
            }
            if(events.isEmpty()) {
                treeMap.remove(first.getKey());
            }
        }
        return event;

	}

	public boolean remove(JEEvent event) {
	    boolean wasRemoved = false;
		if (event!=null) {
			long time = event.getScheduledTime().getTime();
			LinkedList<JEEvent> events = treeMap.get(time);
			if (events != null) {
				wasRemoved = events.remove(event);
				// Same saving as removeFirst(): the bucket is already in
				// hand, so test it directly instead of looking it up again.
				if (events.isEmpty()) {
					treeMap.remove(time);
				}
			}
		}
		return wasRemoved;
	}
	
	
	public int getSize() {
		return this.getList().size();
	}
	
	public List<JEEvent> getList() {
		List<JEEvent> result = new ArrayList<>();
		Collection<LinkedList<JEEvent>> allValues = treeMap.values();
        for(List<JEEvent> list: allValues){
            result.addAll(list);
        }
        return result;
	}

	
	
}
