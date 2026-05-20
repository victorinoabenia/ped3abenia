/***************************************************************************\
 * Copyright 2012--2013, aicas GmbH; all rights reserved.                  *
 * This header, including copyright notice, may not be altered or removed. *
\***************************************************************************/
package com.aicas.examples.realtime.latency;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintStream;

import javax.realtime.AbsoluteTime;
import javax.realtime.AsyncEvent;
import javax.realtime.AsyncEventHandler;
import javax.realtime.BoundAsyncEventHandler;
import javax.realtime.Clock;
import javax.realtime.PeriodicParameters;
import javax.realtime.PeriodicTimer;
import javax.realtime.PriorityParameters;
import javax.realtime.RelativeTime;

/**
 * Measure the latency for firing an AsyncEventHandler.  A Timer
 * is used to to periodically fire every 10msec.  Its handler
 * remembers the time and fires a second AsyncEvent.  The handler
 * of that AsyncEvent event finds the difference and saves that to
 * a histogram with a resolution of 1usec.  A second, slower Timer
 * at a lower priority writes the data to a file.
 */
public class LatencyTest
{
  /** histogram limit in milliseconds */
  public static final int LIMIT = 10;
  public static final int MARGIN = 1000;

  public static final int TRIGGER_PRIORITY = 24;
  public static final int TEST_PRIORITY = 25;
  public static final int MISS_PRIORITY = 26;
  public static final int SAVE_PRIORITY = 5;

  public static final Clock CLOCK = Clock.getRealtimeClock();;

  /**
   * A handler to trigger the test at a given interval.
   */
  private static final class TriggerHandler extends BoundAsyncEventHandler
  {
    private final AsyncEvent event_;
    private final AbsoluteTime base_;

    private TriggerHandler(AbsoluteTime base, AsyncEvent event)
    {
      setSchedulingParameters(new PriorityParameters(TRIGGER_PRIORITY));
      setDaemon(false);
      base_ = base;
      event_ = event;
    }

    @Override
    public void handleAsyncEvent()
    {
      CLOCK.getTime(base_);
      event_.fire();
    }
  }

  private static final class TestHandler extends BoundAsyncEventHandler
  {
    private final AbsoluteTime base_;
    private final int[] histogram_;
    private final RelativeTime min_;
    private final RelativeTime max_;
    private final RelativeTime delta_ = new RelativeTime();
    private static final RelativeTime limit_ = new RelativeTime(LIMIT, -MARGIN);

    /**
     * This is the receiver handler that calculates the latency for a given
     * run and saves it in the histogram.  The histogram saturates at
     * Integer.MAX_VALUE, so that the test can be run forever and still
     * capture any spreading.
     *
     * @param start time of this handler
     * @param interval between fires
     * @param base to compare against
     * @param histogram to store the results
     * @param min of all runs
     * @param max of all runs
     */
    private TestHandler(AbsoluteTime start, RelativeTime interval,
                        AbsoluteTime base, int[] histogram,
                        RelativeTime min, RelativeTime max)
    {
      super(new PriorityParameters(TEST_PRIORITY),
            new PeriodicParameters(start, interval, null, limit_,
                                   null, new MissHandler()),
            null, null, null, false, null);
      setDaemon(false);
      base_ = base;
      histogram_ = histogram;
      min_ = min;
      max_ = max;
    }

    @Override
    public void handleAsyncEvent()
    {
      base_.relative(CLOCK, delta_);
      invert(delta_);

      int index = delta_.getNanoseconds() / 1000 +
        (int)delta_.getMilliseconds() * 1000;

      if (histogram_[index] < Integer.MAX_VALUE)
        {
          histogram_[index]++;
        }

      if (delta_.compareTo(min_) < 0)
        {
          min_.set(delta_.getMilliseconds(),
                   delta_.getNanoseconds());
        }
      else if (delta_.compareTo(max_) > 0)
        {
          max_.set(delta_.getMilliseconds(),
                   delta_.getNanoseconds());
        }
    }
  }

  /**
   * End the program when the deadline is missed.
   */
  private static class MissHandler extends AsyncEventHandler
  {
    public MissHandler()
    {
      setSchedulingParameters(new PriorityParameters(MISS_PRIORITY));
    }

    @Override
    public void handleAsyncEvent()
    {
      System.err.println();
      System.err.println("Limit overrun!");
      System.exit(1);
    }
  }

  /**
   * A handler to save the histogram to a file at regular intervals.
   */
  private static final class SaveHandler extends AsyncEventHandler
  {
    private final File temp_ = new File("histogram.tmp");
    private final File result_ = new File("histogram.dat");
    private final int[] histogram_;
    private final RelativeTime min_;
    private final RelativeTime max_;

    public SaveHandler(int[] histogram, RelativeTime min, RelativeTime max)
    {
      setSchedulingParameters(new PriorityParameters(SAVE_PRIORITY));
      setDaemon(false);
      histogram_ = histogram;
      min_ = min;
      max_ = max;
    }

    @Override
    public void handleAsyncEvent()
    {
      PrintStream out = null;
      try
        {
          boolean saturated = false;
          temp_.createNewFile();
          out = new PrintStream(temp_);
          for (int index = 0; index < histogram_.length; index++)
            {
              out.println("" + index + " " + histogram_[index]);
              if (histogram_[index] == Integer.MAX_VALUE)
                {
                  saturated = true;
                }
            }
          System.out.print("Saving Results: min = " + min_ + " and max = " + max_);
          if (saturated)
            {
              System.out.println(" Saturated!");
            }
          else
            {
              System.out.println();
            }
        }
      catch (FileNotFoundException e)
        {
          e.printStackTrace();
          System.exit(1);
        }
      catch (IOException e)
        {
          e.printStackTrace();
          System.exit(2);
        }
      finally
        {
          if (out != null)
            {
              out.close();
            }
        }
      temp_.renameTo(result_);
    }
  }

  /**
   * @param args are not used
   */
  public static void main(String[] args)
  {
    final AbsoluteTime base = new AbsoluteTime();
    final RelativeTime min = new RelativeTime(Integer.MAX_VALUE, 0);
    final RelativeTime max = new RelativeTime(Integer.MIN_VALUE, 0);
    final int[] histogram = new int[LIMIT * 1000];

    RelativeTime test_interval = new RelativeTime(LIMIT, 0);
    RelativeTime save_interval = new RelativeTime(1000, 0);
    AbsoluteTime start = CLOCK.getTime().add(test_interval);

    AsyncEventHandler inform = new SaveHandler(histogram, min, max);
    AsyncEventHandler handler =
      new TestHandler(start, test_interval, base, histogram, min, max);

    final AsyncEvent event = new AsyncEvent();
    AsyncEventHandler trigger = new TriggerHandler(base, event);
    event.addHandler(handler);

    new PeriodicTimer(start, test_interval, trigger).start();
    new PeriodicTimer(save_interval, save_interval, inform).start();
    System.out.println("Starting");
  }

  /**
   * This will not be needed for JSR 282, since it can be done with the
   * RelativeTime scale method.
   *
   * @param time
   */
  private static void invert(RelativeTime time)
  {
    Long milliseconds = time.getMilliseconds();
    int nanoseconds = time.getNanoseconds();
    time.set(-milliseconds, -nanoseconds);
  }
}
