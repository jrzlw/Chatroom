
import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.*;

public class Message implements Serializable {
    private static final long serialVersionUID=1L;
    public String content;
    public String sender;
    public Date sendTime;
    public int id;
    public int type;
    /** SQLite row id; 0 when the message was never stored (or the database write failed). */
    public long msgId;

    public Message(String Content)
    {
        this.content=Content;
        this.type=MessageType.COMMON;
        this.id=0;
        this.sender="Admin";
        this.sendTime=new Date();
    }
    public Message(String Content,String Sender,int Id) {
        this.sender = Sender;
        this.type = MessageType.COMMON;
        this.content = Content;
        this.sendTime=new Date();
        this.id=Id;
    }
    public Message(int Type)
    {
        this.type = Type;
        this.sendTime=new Date();
    }
    public Message(int Type,String Content)
    {
        this.type=Type;
        this.content=Content;
        this.sendTime=new Date();
    }
    public Message(int Type,int Id)
    {
        this.type=Type;
        this.id=Id;
        this.sendTime=new Date();
    }
    public Message(int Type,String Sender,int Id,Date SendTime)
    {
        this.type=Type;
        this.content=Sender;
        this.sendTime=SendTime;
        this.id=Id;
    }
};
