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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * The scheduler's event queue: a stable priority queue ordered by scheduled
 * time, with same-timestamp events served FIFO.
 *
 * <p>FIFO at equal times matters: 802.11 scenarios routinely schedule many
 * events for the same slot boundary, and {@link JEEventScheduler} depends on
 * them being delivered in the order they were queued. A plain
 * {@link java.util.PriorityQueue} does not promise that.
 *
 * <p>Events of the same time share a {@link Bucket}, a plain FIFO array. The
 * buckets are in a binary heap, earliest time first, and in a hash table by
 * time, so that an event finds its bucket directly. Most events are due "now",
 * when one handler tells the next one to do something, or at a slot boundary
 * that many stations wait for. They only cost one step at the end of a bucket
 * and one at its head, however many other events are waiting.
 */
public class JEEventList {

	/** All events of one time, in the order in which they were queued: positions head to tail - 1. */
	private static final class Bucket {
		private long time;
		private JEEvent[] events = new JEEvent[8];
		private int head;
		private int tail;
		/** Next bucket in the same place of the hash table. */
		private Bucket next;

		private boolean isEmpty() {
			return this.head == this.tail;
		}

		private void add(JEEvent event) {
			if (this.tail == this.events.length) {
				int size = this.tail - this.head;
				// Reuse the places of served events, or double the array if most are still in use.
				JEEvent[] target = size > this.tail / 2 ? new JEEvent[this.tail * 2] : this.events;
				System.arraycopy(this.events, this.head, target, 0, size);
				if (target == this.events) {
					Arrays.fill(this.events, size, this.tail, null);
				}
				this.events = target;
				this.head = 0;
				this.tail = size;
			}
			this.events[this.tail++] = event;
		}

		private JEEvent removeFirst() {
			JEEvent event = this.events[this.head];
			this.events[this.head++] = null;
			return event;
		}

		private boolean remove(JEEvent event) {
			for (int i = this.head; i < this.tail; i++) {
				if (this.events[i] == event) {
					this.tail--;
					System.arraycopy(this.events, i + 1, this.events, i, this.tail - i);
					this.events[this.tail] = null;
					return true;
				}
			}
			return false;
		}
	}

	/**
	 * Binary heap of the buckets by time, no two of the same time. A bucket
	 * stays in it when its last event is taken, because the handler of that
	 * event often queues the next one for the same time. It is dropped when it
	 * is found empty at the top.
	 */
	private Bucket[] heap = new Bucket[64];
	private int heapSize;

	/** The same buckets by time; the length is a power of two. */
	private Bucket[] table = new Bucket[128];

	/** Dropped buckets, linked by {@link Bucket#next}, to be used again. */
	private Bucket spare;

	private int size;

	public boolean isEmpty() {
		return this.size == 0;
	}

	public int getSize() {
		return this.size;
	}

	public void add(JEEvent event) {
		if (event == null) {
			return;
		}
		long time = event.getScheduledTime().getTime();
		Bucket bucket = find(time);
		if (bucket == null) {
			bucket = insertBucket(time);
		}
		bucket.add(event);
		this.size++;
	}

	/** Inspect the earliest event without changing FIFO ordering. Null means empty. */
	public JEEvent peekFirst() {
		if (this.size == 0) {
			return null;
		}
		Bucket first = firstWithEvents();
		return first.events[first.head];
	}

	/** Pops the earliest-scheduled event. Null means empty. */
	public JEEvent removeFirst() {
		if (this.size == 0) {
			return null;
		}
		this.size--;
		return firstWithEvents().removeFirst();
	}

	/**
	 * Removes an event, the one queued first if it was queued more than once.
	 *
	 * @return whether the event was in the queue
	 */
	public boolean remove(JEEvent event) {
		if (event == null) {
			return false;
		}
		Bucket bucket = find(event.getScheduledTime().getTime());
		if (bucket == null || !bucket.remove(event)) {
			return false;
		}
		this.size--;
		return true;
	}

	/** All queued events, in the order in which they would be served. */
	public List<JEEvent> getList() {
		Bucket[] inOrder = Arrays.copyOf(this.heap, this.heapSize);
		Arrays.sort(inOrder, Comparator.comparingLong(bucket -> bucket.time));
		List<JEEvent> result = new ArrayList<>(this.size);
		for (Bucket bucket : inOrder) {
			result.addAll(Arrays.asList(bucket.events).subList(bucket.head, bucket.tail));
		}
		return result;
	}

	/** Only to be called if there is an event. */
	private Bucket firstWithEvents() {
		while (this.heap[0].isEmpty()) {
			dropFirstBucket();
		}
		return this.heap[0];
	}

	private static int place(long time, Bucket[] table) {
		long mixed = time * 0x9E3779B97F4A7C15L; // spreads neighbouring times over the upper bits
		return (int) (mixed >>> 40) & (table.length - 1);
	}

	private Bucket find(long time) {
		Bucket bucket = this.table[place(time, this.table)];
		while (bucket != null && bucket.time != time) {
			bucket = bucket.next;
		}
		return bucket;
	}

	private Bucket insertBucket(long time) {
		Bucket bucket = this.spare;
		if (bucket == null) {
			bucket = new Bucket();
		} else {
			this.spare = bucket.next;
		}
		bucket.time = time;
		if (this.heapSize == this.heap.length) {
			this.heap = Arrays.copyOf(this.heap, this.heapSize * 2);
			this.table = new Bucket[this.table.length * 2];
			for (int i = 0; i < this.heapSize; i++) {
				putInTable(this.heap[i]);
			}
		}
		putInTable(bucket);
		int i = this.heapSize++;
		while (i > 0 && this.heap[(i - 1) / 2].time > time) {
			this.heap[i] = this.heap[(i - 1) / 2];
			i = (i - 1) / 2;
		}
		this.heap[i] = bucket;
		return bucket;
	}

	private void putInTable(Bucket bucket) {
		int place = place(bucket.time, this.table);
		bucket.next = this.table[place];
		this.table[place] = bucket;
	}

	private void dropFirstBucket() {
		Bucket dropped = this.heap[0];
		// The last one in the heap takes its place and sinks.
		Bucket last = this.heap[--this.heapSize];
		this.heap[this.heapSize] = null;
		int i = 0;
		for (int child = 1; child < this.heapSize; child = 2 * i + 1) {
			if (child + 1 < this.heapSize && this.heap[child + 1].time < this.heap[child].time) {
				child++;
			}
			if (last.time <= this.heap[child].time) {
				break;
			}
			this.heap[i] = this.heap[child];
			i = child;
		}
		if (this.heapSize > 0) {
			this.heap[i] = last;
		}
		int place = place(dropped.time, this.table);
		if (this.table[place] == dropped) {
			this.table[place] = dropped.next;
		} else {
			Bucket before = this.table[place];
			while (before.next != dropped) {
				before = before.next;
			}
			before.next = dropped.next;
		}
		dropped.head = 0;
		dropped.tail = 0;
		dropped.next = this.spare;
		this.spare = dropped;
	}
}
