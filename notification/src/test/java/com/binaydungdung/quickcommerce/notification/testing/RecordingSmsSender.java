package com.binaydungdung.quickcommerce.notification.testing;

import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import com.binaydungdung.quickcommerce.notification.sms.services.SmsSender;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps every SMS instead of sending it, so a test can read the code. SMS are sent on a background thread after the
 * transaction commits, so reading one waits a few seconds for it to arrive.
 */
public class RecordingSmsSender implements SmsSender {

    private static final Pattern CODE = Pattern.compile("^([0-9]{6}) is your Quick Commerce");
    private static final long WAIT_MILLIS = TimeUnit.SECONDS.toMillis(5);

    private final List<SmsMessage> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(SmsMessage message) {
        sent.add(message);
    }

    /** Every SMS sent to the number so far, without waiting. */
    public List<SmsMessage> sentTo(MobileNumber number) {
        return sent.stream().filter(message -> message.to().equals(number)).toList();
    }

    /** Waits until the number has had {@code count} SMS, then returns the code in the newest one. */
    public String codeNumber(int count, MobileNumber number) {
        long deadline = System.currentTimeMillis() + WAIT_MILLIS;
        while (sentTo(number).size() < count) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("SMS number " + count + " never reached " + number + "; got "
                        + sentTo(number).size());
            }
            pause();
        }
        List<SmsMessage> messages = sentTo(number);
        Matcher matcher = CODE.matcher(messages.get(count - 1).body());
        if (!matcher.find()) {
            throw new AssertionError("SMS number " + count + " to " + number + " has no code");
        }
        return matcher.group(1);
    }

    /** The code in the first SMS to the number. */
    public String firstCode(MobileNumber number) {
        return codeNumber(1, number);
    }

    /**
     * Gives a background send that was started a moment ago time to arrive, then returns how many SMS the number
     * has had. Used to check that nothing was sent.
     */
    public int countAfterAWhile(MobileNumber number) {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return sentTo(number).size();
    }

    public void clear() {
        sent.clear();
    }

    private static void pause() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
